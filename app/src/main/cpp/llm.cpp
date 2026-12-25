// Runs the GGUF models on the phone with llama.cpp. Both are loaded once and stay; one of them works at a time.
// The model keeps what it has already read, so a follow-up question only reads the new words.
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <dirent.h>
#include <exception>
#include <mutex>
#include <sched.h>
#include <iterator>
#include <string>
#include <thread>
#include <vector>
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "AiHelper", __VA_ARGS__)
#else
#define LOG(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#endif

namespace {

// What a model knew right after reading some text, so that it can go back there. Models with a running memory (LFM2, Qwen3.5) can't forget
// just their last words, as others can: without this they would read everything again for each question.
struct Kept {
    std::vector<llama_token> tokens;
    std::vector<uint8_t> state;
};
struct Loaded {
    bool no_think = false;  // for a model that would think aloud before it answers: it gets an empty thought instead
    std::vector<Kept> kept;
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    std::vector<llama_token> seen;  // the tokens the model has already read, in order
    ggml_threadpool_t pool = nullptr;       // the threads that write
    ggml_threadpool_t read_pool = nullptr;  // those that read, when that is another number of them
    std::vector<int> tids;                  // Android's numbers of the threads of both
};
Loaded g_loaded[2];
Loaded *g = &g_loaded[0];  // the one at work; changed only while g_lock is held
std::atomic<bool> g_stop{false};
std::atomic<bool> g_measuring{false};
std::atomic<float> g_progress{0};  // how much of the model at work has been loaded, 0 to 1
std::mutex g_lock;
bool g_backends = false;
// The threads that do the sums. They are made once for each load and kept: making new ones for every word costs time, and a
// phone first puts a new thread on a slow core.
decltype(ggml_threadpool_free) *g_pool_free = nullptr;

int64_t now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

// The thread that asks for an answer does a share of the sums, so llama.cpp ties it to the fast cores with the others. It belongs to the
// app, which uses it for other things afterwards: it gets its freedom back here.
struct FreeAgain {
    cpu_set_t before;
    bool known;
    FreeAgain() { known = sched_getaffinity(0, sizeof(before), &before) == 0; }
    ~FreeAgain() { if (known) sched_setaffinity(0, sizeof(before), &before); }
};

void on_log(ggml_log_level level, const char *text, void *) {
    // CONT carries only the dots of the loading bar
    if (level >= GGML_LOG_LEVEL_WARN && level != GGML_LOG_LEVEL_CONT) LOG("%s", text);
}

void free_pools() {
    if (g->read_pool) g_pool_free(g->read_pool);
    if (g->pool) g_pool_free(g->pool);
    g->pool = g->read_pool = nullptr;
}

void free_all() {
    if (g->ctx) llama_free(g->ctx);
    if (g->model) llama_model_free(g->model);
    free_pools();  // only after the context that uses them is gone
    g->ctx = nullptr;
    g->model = nullptr;
    g->seen.clear();
    g->kept.clear();
}

std::string jstr(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

// Java strings come as modified UTF-8 from GetStringUTFChars, which breaks emoji. Take real UTF-8 bytes instead.
std::string jbytes(JNIEnv *env, jbyteArray a) {
    const jsize n = env->GetArrayLength(a);
    std::string out(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

// How many bytes at the start of s are whole UTF-8 characters.
size_t whole_utf8(const std::string &s) {
    size_t i = 0, ok = 0;
    while (i < s.size()) {
        const auto c = static_cast<unsigned char>(s[i]);
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
        if (i + len > s.size()) break;
        i += len;
        ok = i;
    }
    return ok;
}

const char *NO_THOUGHT = "<think>\n\n</think>\n\n";

// Gemma 4 has marks of its own, which llama.cpp's simple formatter doesn't know: it would use another model's marks, and the answers would
// be poor. This is what Gemma's own template gives with thinking off.
std::string format_gemma(const std::vector<std::string> &roles, const std::vector<std::string> &texts, bool add_ass) {
    auto trim = [](const std::string &t) {
        const size_t a = t.find_first_not_of(" \t\r\n");
        return a == std::string::npos ? std::string() : t.substr(a, t.find_last_not_of(" \t\r\n") - a + 1);
    };
    std::string out;
    for (size_t i = 0; i < roles.size(); i++) {
        const bool model = roles[i] == "assistant";
        // an answer stays exactly what the model has written, so that it isn't read again
        out += "<|turn>" + (model ? "model" : roles[i]) + "\n" + (model ? texts[i] : trim(texts[i])) + "<turn|>\n";
    }
    return add_ass ? out + "<|turn>model\n" : out;
}

std::string format_chat(const std::vector<std::string> &roles, std::vector<std::string> texts, bool add_ass = true) {
    // earlier answers keep the empty thought too: the text must stay what the model has really read
    if (g->no_think) for (size_t i = 0; i < roles.size(); i++) if (roles[i] == "assistant") texts[i] = NO_THOUGHT + texts[i];
    std::vector<llama_chat_message> msgs;
    for (size_t i = 0; i < roles.size(); i++) msgs.push_back({roles[i].c_str(), texts[i].c_str()});
    const char *tmpl = llama_model_chat_template(g->model, nullptr);
    if (tmpl && std::string(tmpl).find("<|turn>") != std::string::npos) return format_gemma(roles, texts, add_ass);
    size_t total = 0;
    for (auto &t : texts) total += t.size();
    std::vector<char> buf(total * 2 + 1024);
    for (const char *t : {tmpl, "chatml"}) {
        if (!t) continue;
        int32_t n = llama_chat_apply_template(t, msgs.data(), msgs.size(), add_ass, buf.data(), (int32_t) buf.size());
        if (n > (int32_t) buf.size()) {
            buf.resize(n + 1);
            n = llama_chat_apply_template(t, msgs.data(), msgs.size(), add_ass, buf.data(), (int32_t) buf.size());
        }
        if (n >= 0) return std::string(buf.data(), n) + (add_ass && g->no_think ? NO_THOUGHT : "");
    }
    return {};
}

// One step of the model. llama.cpp can report trouble as a C++ exception, which must not leave this file.
bool run_model(llama_batch_ext *batch) {
    try {
        if (llama_process(g->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) return false;
        llama_synchronize(g->ctx);
        return true;
    } catch (const std::exception &e) {
        LOG("the model stopped: %s", e.what());
        return false;
    }
}

// Puts one token, the next in the chat, into the model.
bool step_one(llama_batch_ext *batch, llama_token tok) {
    llama_batch_ext_clear(batch);
    const int32_t idx = llama_batch_ext_add_token(batch, 0, tok);
    if (idx < 0) return false;
    const llama_pos pos = (llama_pos) g->seen.size();
    llama_batch_ext_set_pos(batch, idx, &pos);
    llama_batch_ext_set_output_logits(batch, idx, true);
    if (!run_model(batch)) return false;
    g->seen.push_back(tok);
    return true;
}

void forget_chat() {
    llama_memory_clear(llama_get_memory(g->ctx), true);
    g->seen.clear();
}

// Reads tokens [from, to) of `tokens` into the model, a batch at a time. Asks for an answer after the last one.
bool read_tokens(const std::vector<llama_token> &tokens, size_t from) {
    const size_t step = llama_n_batch(g->ctx);
    llama_batch_ext *batch = llama_batch_ext_init(g->ctx);
    bool ok = true;
    for (size_t i = from; i < tokens.size() && ok; i += step) {
        llama_batch_ext_clear(batch);
        const size_t end = std::min(tokens.size(), i + step);
        for (size_t j = i; j < end; j++) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[j]);
            if (idx < 0) { ok = false; break; }
            const llama_pos pos = (llama_pos) j;
            llama_batch_ext_set_pos(batch, idx, &pos);
            llama_batch_ext_set_output_logits(batch, idx, j + 1 == tokens.size());
        }
        if (ok && !run_model(batch)) ok = false;
        if (ok) g->seen.insert(g->seen.end(), tokens.begin() + (long) i, tokens.begin() + (long) end);
        if (g_stop.load()) ok = false;
    }
    llama_batch_ext_free(batch);
    return ok;
}

// Forgets what the model has read beyond what `tokens` begins with. Returns how many of them it still knows.
size_t go_back(const std::vector<llama_token> &tokens) {
    size_t keep = 0;
    while (keep < g->seen.size() && keep < tokens.size() && g->seen[keep] == tokens[keep]) keep++;
    if (keep == tokens.size() && keep > 0) keep--;  // it must read at least one token to answer
    if (keep == g->seen.size()) return keep;
    if (keep > 0 && llama_memory_seq_rm(llama_get_memory(g->ctx), 0, (llama_pos) keep, -1)) {
        g->seen.resize(keep);
        return keep;
    }
    forget_chat();
    const Kept *best = nullptr;
    for (const auto &k : g->kept)
        if (k.tokens.size() < tokens.size() && std::equal(k.tokens.begin(), k.tokens.end(), tokens.begin()) && (!best || k.tokens.size() > best->tokens.size())) best = &k;
    if (!best) return 0;
    if (llama_state_seq_set_data(g->ctx, best->state.data(), best->state.size(), 0) == 0) { forget_chat(); return 0; }
    g->seen = best->tokens;
    return g->seen.size();
}

void keep_here() {
    Kept k;
    k.tokens = g->seen;
    k.state.resize(llama_state_seq_get_size(g->ctx, 0));
    k.state.resize(llama_state_seq_get_data(g->ctx, k.state.data(), k.state.size(), 0));
    if (!k.state.empty()) g->kept.push_back(std::move(k));
}

// The numbers of this app's threads.
std::vector<int> thread_ids() {
    std::vector<int> out;
    if (DIR *d = opendir("/proc/self/task")) {
        while (const dirent *e = readdir(d)) if (const int id = atoi(e->d_name)) out.push_back(id);
        closedir(d);
    }
    std::sort(out.begin(), out.end());
    return out;
}

ggml_threadpool_t make_pool(decltype(ggml_threadpool_new) *make, int n_threads, jlong cores) {
    ggml_threadpool_params params = ggml_threadpool_params_default(n_threads);
    // all of its threads may use any of these cores, and no other
    for (int i = 0; i < 63 && i < GGML_MAX_N_THREADS; i++) params.cpumask[i] = (cores >> i) & 1;
    return make(&params);
}

// Sets how many threads write and read, and on which cores (one bit each, 0 for any).
void use_threads(int n_write, int n_read, jlong write_cores, jlong read_cores) {
    llama_detach_threadpool(g->ctx);
    free_pools();
    llama_set_n_threads(g->ctx, n_write, n_read);
    ggml_backend_dev_t cpu = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    if (!cpu) return;
    ggml_backend_reg_t reg = ggml_backend_dev_backend_reg(cpu);
    auto make = reinterpret_cast<decltype(ggml_threadpool_new) *>(ggml_backend_reg_get_proc_address(reg, "ggml_threadpool_new"));
    g_pool_free = reinterpret_cast<decltype(ggml_threadpool_free) *>(ggml_backend_reg_get_proc_address(reg, "ggml_threadpool_free"));
    if (!make || !g_pool_free) return;
    const std::vector<int> before = thread_ids();
    g->pool = make_pool(make, n_write, write_cores);
    if (n_read != n_write || read_cores != write_cores) g->read_pool = make_pool(make, n_read, read_cores);
    if (g->pool) llama_attach_threadpool(g->ctx, g->pool, g->read_pool ? g->read_pool : g->pool);
    const std::vector<int> after = thread_ids();
    g->tids.clear();
    std::set_difference(after.begin(), after.end(), before.begin(), before.end(), std::back_inserter(g->tids));
}

// Sums that each wait for the one before, so that a core does exactly one in each beat of its clock. Returns the clock in MHz.
double beats(int64_t ms) {
    const int64_t end = now_ms() + ms;
    const auto t0 = std::chrono::steady_clock::now();
    int64_t done = 0;
    uint64_t x = 1, y = 3;
    while (now_ms() < end) {
        for (int i = 0; i < 20000; i++) {
#if defined(__aarch64__)
            __asm__ volatile("add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n add %0,%0,%1\n" : "+r"(x) : "r"(y));
#elif defined(__x86_64__)
            __asm__ volatile("add %1,%0\n add %1,%0\n add %1,%0\n add %1,%0\n add %1,%0\n add %1,%0\n add %1,%0\n add %1,%0\n" : "+r"(x) : "r"(y));
#endif
        }
        done += 20000 * 8;
    }
    return (double) done / std::chrono::duration<double, std::micro>(std::chrono::steady_clock::now() - t0).count();
}

bool stay_on(int core) {
    cpu_set_t one;
    CPU_ZERO(&one);
    CPU_SET(core, &one);
    return sched_setaffinity(0, sizeof(one), &one) == 0;
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeInit(JNIEnv *env, jobject, jstring lib_dir, jstring only) {
    std::lock_guard<std::mutex> hold(g_lock);
    if (g_backends) return;
    llama_log_set(on_log, nullptr);
    // the CPU part comes in several builds; this picks the fastest one the phone's processor can run
    // unless the app names one that is known to suit it better
    const std::string one = jstr(env, only);
    if (one.empty() || !ggml_backend_load((jstr(env, lib_dir) + "/" + one).c_str())) ggml_backend_load_all_from_path(jstr(env, lib_dir).c_str());
    llama_backend_init();
    g_backends = true;
}

// 0 when loaded, 1 when the file can't be read as a model, 2 when there isn't memory for the chat.
JNIEXPORT jint JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeLoad(JNIEnv *env, jobject, jint slot, jstring path, jint n_ctx, jint n_write, jint n_read, jlong write_cores, jlong read_cores, jboolean no_think, jint gpu_layers) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    free_all();
    g->no_think = no_think;
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = gpu_layers;
    // without layers for it the graphics chip gets nothing at all to do, also not single steps
    ggml_backend_dev_t none[] = {nullptr};
    if (gpu_layers == 0) mp.devices = none;
    g_progress = 0;
    mp.progress_callback = [](float part, void *) { g_progress = part; return true; };
    try {
        g->model = llama_model_load_from_file(jstr(env, path).c_str(), mp);
        if (!g->model) return 1;
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = (uint32_t) std::min<int>(n_ctx, llama_model_n_ctx_train(g->model));
        cp.n_batch = 512;
        cp.n_ubatch = 512;
        cp.n_threads = n_write;
        cp.n_threads_batch = n_read;
        g->ctx = llama_init_from_model(g->model, cp);
        // a measurement ends at once when someone asks something; its half-done sums are thrown away. An answer ends between two words.
        if (g->ctx) llama_set_abort_callback(g->ctx, [](void *) { return g_measuring.load() && g_stop.load(); }, nullptr);
        if (g->ctx) use_threads(n_write, n_read, write_cores, read_cores);
    } catch (const std::exception &e) {
        LOG("not loaded: %s", e.what());
    }
    if (!g->ctx) { free_all(); return 2; }
    LOG("loaded, %d threads write, %d read%s, context %u", n_write, n_read, g->pool ? " kept ready" : "", llama_n_ctx(g->ctx));
    return 0;
}

void read_chat(JNIEnv *env, jobjectArray jroles, jobjectArray jtexts, std::vector<std::string> &roles, std::vector<std::string> &texts) {
    const jsize n = env->GetArrayLength(jroles);
    for (jsize i = 0; i < n; i++) {
        auto r = (jstring) env->GetObjectArrayElement(jroles, i);
        auto t = (jbyteArray) env->GetObjectArrayElement(jtexts, i);
        roles.push_back(jstr(env, r));
        texts.push_back(jbytes(env, t));
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(t);
    }
}

// Reads what every question begins with ahead of time (the instructions, and examples if there are any), so that a question only has to read itself. What it has read is kept in the file
// jkept, so that the next start takes it from there. 0 when done, 1 when it came from the file.
JNIEXPORT jint JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeWarm(JNIEnv *env, jobject, jint slot, jobjectArray jroles, jobjectArray jtexts, jstring jkept) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    g_stop = false;
    if (!g->ctx) return -1;
    std::vector<std::string> roles, texts;
    read_chat(env, jroles, jtexts, roles, texts);
    const std::string prompt = format_chat(roles, texts, false);
    const llama_vocab *vocab = llama_model_get_vocab(g->model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    const int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    if (nt <= 0 || nt >= (int32_t) llama_n_ctx(g->ctx) / 2) return -3;
    tokens.resize(nt);
    for (const auto &k : g->kept) if (k.tokens == tokens) return 0;
    const std::string kept = jstr(env, jkept);
    if (!kept.empty()) {
        std::vector<llama_token> had(tokens.size() + 1);
        size_t n = 0;
        forget_chat();
        try {
            if (llama_state_seq_load_file(g->ctx, kept.c_str(), 0, had.data(), had.size(), &n) > 0 && n == tokens.size() && std::equal(tokens.begin(), tokens.end(), had.begin())) {
                g->seen = tokens;
                keep_here();
                return 1;
            }
        } catch (const std::exception &e) { LOG("kept text not used: %s", e.what()); }
        forget_chat();
    }
    if (!read_tokens(tokens, go_back(tokens))) { forget_chat(); return -3; }
    keep_here();
    if (!kept.empty()) {
        // written under another name first, so that a file cut short is never read
        const std::string part = kept + ".part";
        try {
            if (llama_state_seq_save_file(g->ctx, part.c_str(), 0, tokens.data(), tokens.size()) > 0) std::rename(part.c_str(), kept.c_str());
        } catch (const std::exception &e) { LOG("text not kept: %s", e.what()); }
    }
    return 0;
}

// Loads the part of llama.cpp for the graphics chip from the file `path`. Returns the chip's name, or nothing when it can't be used.
JNIEXPORT jstring JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeGpu(JNIEnv *env, jobject, jstring path) {
    std::lock_guard<std::mutex> hold(g_lock);
    try {
        ggml_backend_reg_t reg = ggml_backend_load(jstr(env, path).c_str());
        if (reg && ggml_backend_reg_dev_count(reg) > 0) return env->NewStringUTF(ggml_backend_dev_description(ggml_backend_reg_dev_get(reg, 0)));
    } catch (const std::exception &e) { LOG("no graphics chip: %s", e.what()); }
    return env->NewStringUTF("");
}

// For comparing two ways to run a model. Reads the chat and returns, step by step, the word the model finds most likely. With `given`, the
// next step goes on from the given word, not from its own: so one difference doesn't change all that follows.
JNIEXPORT jintArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeLikely(
        JNIEnv *env, jobject, jint slot, jobjectArray jroles, jobjectArray jtexts, jintArray jgiven, jint n) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    g_stop = false;
    if (!g->ctx) return env->NewIntArray(0);
    std::vector<jint> given(env->GetArrayLength(jgiven));
    if (!given.empty()) { env->GetIntArrayRegion(jgiven, 0, (jsize) given.size(), given.data()); n = (jint) given.size(); }
    std::vector<std::string> roles, texts;
    read_chat(env, jroles, jtexts, roles, texts);
    const std::string prompt = format_chat(roles, texts);
    const llama_vocab *vocab = llama_model_get_vocab(g->model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    const int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    if (nt <= 0 || nt + n >= (int32_t) llama_n_ctx(g->ctx)) return env->NewIntArray(0);
    tokens.resize(nt);
    forget_chat();
    std::vector<jint> out;
    llama_batch_ext *batch = llama_batch_ext_init(g->ctx);
    bool ok = read_tokens(tokens, 0);
    const int32_t n_vocab = llama_vocab_n_tokens(vocab);
    for (jint i = 0; ok && i < n; i++) {
        const float *l = llama_get_logits_ith(g->ctx, -1);
        if (!l) break;
        // a broken driver can give numbers that aren't numbers; they must not count as right
        const jint best = std::isfinite(l[0]) ? (jint) (std::max_element(l, l + n_vocab) - l) : -1;
        out.push_back(best);
        if (best < 0) break;
        if (i + 1 < n) ok = step_one(batch, given.empty() ? best : given[i]);
    }
    llama_batch_ext_free(batch);
    forget_chat();
    jintArray a = env->NewIntArray((jsize) out.size());
    env->SetIntArrayRegion(a, 0, (jsize) out.size(), out.data());
    return a;
}

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeThreads(JNIEnv *, jobject, jint slot, jint n_write, jint n_read, jlong write_cores, jlong read_cores) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    if (g->ctx) use_threads(n_write, n_read, write_cores, read_cores);
}

// Measures the model as it is set now: reads n_read tokens and writes n_write, of no meaning. Returns the microseconds of both, or nothing
// when it was stopped. What the model has read of the open chat
// is put back afterwards.
JNIEXPORT jlongArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeSpeed(JNIEnv *env, jobject, jint slot, jint n_read, jint n_write) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    g_stop = false;
    if (!g->ctx || n_read + n_write >= (int) llama_n_ctx(g->ctx)) return env->NewLongArray(0);
    auto now = [] { return std::chrono::steady_clock::now(); };
    auto us = [](auto a, auto b) { return (jlong) std::chrono::duration_cast<std::chrono::microseconds>(b - a).count(); };
    const int32_t n_vocab = llama_vocab_n_tokens(llama_model_get_vocab(g->model));
    auto word = [&](int i) { return (llama_token) (1000 + (i * 7919) % (n_vocab / 2)); };
    std::vector<llama_token> tokens;
    for (int i = 0; i < n_read; i++) tokens.push_back(word(i));
    Kept chat;
    if (!g->seen.empty()) {
        chat.tokens = g->seen;
        chat.state.resize(llama_state_seq_get_size(g->ctx, 0));
        chat.state.resize(llama_state_seq_get_data(g->ctx, chat.state.data(), chat.state.size(), 0));
    }
    forget_chat();
    g_measuring = true;
    const auto t0 = now();
    bool ok = read_tokens(tokens, 0);
    const auto t1 = now();
    llama_batch_ext *batch = llama_batch_ext_init(g->ctx);
    for (int i = 0; ok && i < n_write; i++) ok = !g_stop.load() && step_one(batch, word(n_read + i));
    const auto t2 = now();
    g_measuring = false;
    llama_batch_ext_free(batch);
    forget_chat();
    if (!chat.state.empty()) {
        if (llama_state_seq_set_data(g->ctx, chat.state.data(), chat.state.size(), 0) > 0) g->seen = chat.tokens;
        else forget_chat();
    }
    if (!ok) return env->NewLongArray(0);
    const jlong out[2] = {us(t0, t1), us(t1, t2)};
    jlongArray a = env->NewLongArray(2);
    env->SetLongArrayRegion(a, 0, 2, out);
    return a;
}

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeStop(JNIEnv *, jobject) { g_stop = true; }

JNIEXPORT jfloat JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeProgress(JNIEnv *, jobject) { return g_progress.load(); }

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeUnload(JNIEnv *, jobject, jint slot) {
    g_stop = true;
    std::lock_guard<std::mutex> hold(g_lock);
    g = &g_loaded[slot];
    free_all();
}

// The threads that work for the model in this slot, as Android numbers them.
JNIEXPORT jintArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeTids(JNIEnv *env, jobject, jint slot) {
    std::lock_guard<std::mutex> hold(g_lock);
    const std::vector<int> &t = g_loaded[slot].tids;
    jintArray a = env->NewIntArray((jsize) t.size());
    env->SetIntArrayRegion(a, 0, (jsize) t.size(), t.data());
    return a;
}

// The real clock of each of the given cores in MHz, all of them at work at the same time for `ms`. 0 for a core Android doesn't give.
JNIEXPORT jdoubleArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeClocks(JNIEnv *env, jobject, jintArray jcores, jint ms) {
    std::vector<jint> cores(env->GetArrayLength(jcores));
    env->GetIntArrayRegion(jcores, 0, (jsize) cores.size(), cores.data());
    std::vector<jdouble> mhz(cores.size(), 0);
    std::vector<std::thread> work;
    for (size_t i = 0; i < cores.size(); i++) work.emplace_back([&, i] { if (stay_on(cores[i])) mhz[i] = beats(ms); });
    for (auto &t : work) t.join();
    jdoubleArray a = env->NewDoubleArray((jsize) mhz.size());
    env->SetDoubleArrayRegion(a, 0, (jsize) mhz.size(), mhz.data());
    return a;
}

// How fast the given cores read memory together, in GB a second. Every word the model writes needs all of the model read once.
JNIEXPORT jdouble JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeMemory(JNIEnv *env, jobject, jintArray jcores, jint ms) {
    std::vector<jint> cores(env->GetArrayLength(jcores));
    env->GetIntArrayRegion(jcores, 0, (jsize) cores.size(), cores.data());
    if (cores.empty()) return 0;
    const size_t words = (96u << 20) / sizeof(uint64_t), share = words / cores.size();
    std::vector<uint64_t> data(words, 1);
    std::atomic<int64_t> bytes{0};
    std::atomic<uint64_t> keep{0};
    const auto t0 = std::chrono::steady_clock::now();
    const int64_t end = now_ms() + ms;
    std::vector<std::thread> work;
    for (size_t i = 0; i < cores.size(); i++) work.emplace_back([&, i] {
        stay_on(cores[i]);
        uint64_t sum = 0;
        while (now_ms() < end) {
            const uint64_t *p = data.data() + i * share;
            for (size_t j = 0; j < share; j++) sum += p[j];
            bytes += (int64_t) (share * sizeof(uint64_t));
            keep += sum;
        }
    });
    for (auto &t : work) t.join();
    return (double) bytes.load() / 1e9 / std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
}

JNIEXPORT jstring JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeSystemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

// Writes an answer to the chat. Each piece of text goes to callback.piece(byte[]), which returns false to stop.
// Returns {result, prompt tokens, tokens reused, new tokens, ms reading, ms writing}.
// result: 0 done, 1 stopped, -1 no model, -2 the chat is too long for the model's memory, -3 the model failed.
JNIEXPORT jlongArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeChat(
        JNIEnv *env, jobject, jint slot, jobjectArray jroles, jobjectArray jtexts, jint max_new, jfloat temp, jobject callback) {
    std::lock_guard<std::mutex> hold(g_lock);
    FreeAgain free_again;
    g = &g_loaded[slot];
    g_stop = false;
    jlong out[6] = {-1, 0, 0, 0, 0, 0};
    auto give = [&]() {
        jlongArray a = env->NewLongArray(6);
        env->SetLongArrayRegion(a, 0, 6, out);
        return a;
    };
    if (!g->ctx) return give();

    std::vector<std::string> roles, texts;
    read_chat(env, jroles, jtexts, roles, texts);
    const std::string prompt = format_chat(roles, texts, max_new > 0);  // 0: only read, up to the next question
    const llama_vocab *vocab = llama_model_get_vocab(g->model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    if (nt < 0) {
        tokens.resize(-nt);
        nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    }
    if (nt <= 0) { out[0] = -3; return give(); }
    tokens.resize(nt);
    out[1] = nt;
    const int n_ctx = (int) llama_n_ctx(g->ctx);
    if (nt + std::max(64, (int) max_new / 4) >= n_ctx) { out[0] = -2; return give(); }

    // keep what the model already read of this chat, and forget the rest
    if (max_new == 0 && tokens == g->seen) { out[0] = 0; return give(); }
    const size_t keep = go_back(tokens);
    out[2] = (jlong) keep;

    const int64_t t0 = now_ms();
    if (!read_tokens(tokens, keep)) {
        out[0] = g_stop.load() ? 1 : -3;
        forget_chat();
        return give();
    }
    const int64_t t1 = now_ms();
    out[4] = t1 - t0;

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.05f, 0.0f, 0.0f));
    if (temp <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    jclass cls = env->GetObjectClass(callback);
    jmethodID piece = env->GetMethodID(cls, "piece", "([B)Z");
    std::string pending;
    llama_batch_ext *batch = llama_batch_ext_init(g->ctx);
    int result = 0;
    char buf[256];
    for (int i = 0; i < max_new; i++) {
        if (g_stop.load()) { result = 1; break; }
        if ((int) g->seen.size() + 1 >= n_ctx) break;
        const llama_token tok = llama_sampler_sample(smpl, g->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        const int32_t len = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, false);
        if (len > 0) pending.append(buf, len);
        out[3]++;
        const size_t whole = whole_utf8(pending);
        if (whole > 0) {
            jbyteArray bytes = env->NewByteArray((jsize) whole);
            env->SetByteArrayRegion(bytes, 0, (jsize) whole, reinterpret_cast<const jbyte *>(pending.data()));
            const jboolean go = env->CallBooleanMethod(callback, piece, bytes);
            env->DeleteLocalRef(bytes);
            pending.erase(0, whole);
            if (env->ExceptionCheck() || !go) { result = 1; break; }
        }
        if (!step_one(batch, tok)) { result = -3; break; }
    }
    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    out[0] = result;
    out[5] = now_ms() - t1;
    return give();
}

}  // extern "C"
