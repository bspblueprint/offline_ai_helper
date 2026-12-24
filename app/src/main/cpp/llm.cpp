// Runs a small GGUF model on the phone with llama.cpp. One chat at a time.
// The model keeps what it has already read, so a follow-up question only reads the new words.
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <dlfcn.h>
#include <exception>
#include <mutex>
#include <string>
#include <vector>
#include "ggml-backend.h"
#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "AiHelper", __VA_ARGS__)
#else
#include <cstdio>
#define LOG(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#endif

namespace {

llama_model *g_model = nullptr;
llama_context *g_ctx = nullptr;
std::vector<llama_token> g_seen;  // the tokens the model has already read, in order
std::atomic<bool> g_stop{false};
std::mutex g_lock;
bool g_backends = false;
std::string g_lib_dir;
ggml_backend_dev_t g_gpu = nullptr;  // the phone's graphics chip, once gpu() has found one that can run a model
std::string g_gpu_answer;            // what gpu() found, so it looks only once
std::vector<llama_token> g_test;     // what the processor wrote in the speed test, for the graphics chip to write again

int64_t now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

void on_log(ggml_log_level level, const char *text, void *) {
    // CONT carries only the dots of the loading bar
    if (level >= GGML_LOG_LEVEL_WARN && level != GGML_LOG_LEVEL_CONT) LOG("%s", text);
}

void free_all() {
    if (g_ctx) llama_free(g_ctx);
    if (g_model) llama_model_free(g_model);
    g_ctx = nullptr;
    g_model = nullptr;
    g_seen.clear();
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

std::string format_chat(const std::vector<std::string> &roles, const std::vector<std::string> &texts, bool add_ass = true) {
    std::vector<llama_chat_message> msgs;
    for (size_t i = 0; i < roles.size(); i++) msgs.push_back({roles[i].c_str(), texts[i].c_str()});
    const char *tmpl = llama_model_chat_template(g_model, nullptr);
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
        if (n >= 0) return std::string(buf.data(), n);
    }
    return {};
}

// One step of the model. The graphics chip's driver reports trouble as a C++ exception, which must not leave this file.
bool run_model(llama_batch_ext *batch) {
    try {
        if (llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) return false;
        llama_synchronize(g_ctx);  // the graphics chip works on its own; wait for it here, where its trouble is caught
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
    const llama_pos pos = (llama_pos) g_seen.size();
    llama_batch_ext_set_pos(batch, idx, &pos);
    llama_batch_ext_set_output_logits(batch, idx, true);
    if (!run_model(batch)) return false;
    g_seen.push_back(tok);
    return true;
}

void forget_chat() {
    llama_memory_clear(llama_get_memory(g_ctx), true);
    g_seen.clear();
}

// The word piece the model finds most likely next.
llama_token most_likely() {
    const float *logits = llama_get_logits_ith(g_ctx, -1);
    const int32_t n = llama_vocab_n_tokens(llama_model_get_vocab(g_model));
    return logits ? (llama_token) (std::max_element(logits, logits + n) - logits) : -1;
}

// The Vulkan version of this Android, 0 without Vulkan. Only asks Android's own loader, not the graphics driver.
uint32_t vulkan_version() {
    void *lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) lib = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return 0;
    uint32_t v = (1u << 22);
    auto ask = reinterpret_cast<int32_t (*)(uint32_t *)>(dlsym(lib, "vkEnumerateInstanceVersion"));
    if (ask) ask(&v);
    dlclose(lib);
    return v;
}

// Reads tokens [from, to) of `tokens` into the model, a batch at a time. Asks for an answer after the last one.
bool read_tokens(const std::vector<llama_token> &tokens, size_t from) {
    const size_t step = llama_n_batch(g_ctx);
    llama_batch_ext *batch = llama_batch_ext_init(g_ctx);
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
        if (ok) g_seen.insert(g_seen.end(), tokens.begin() + (long) i, tokens.begin() + (long) end);
        if (g_stop.load()) ok = false;
    }
    llama_batch_ext_free(batch);
    return ok;
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeInit(JNIEnv *env, jobject, jstring lib_dir) {
    std::lock_guard<std::mutex> hold(g_lock);
    if (g_backends) return;
    llama_log_set(on_log, nullptr);
    // the CPU part comes in several builds; this picks the fastest one the phone's processor can run
    g_lib_dir = jstr(env, lib_dir);
    ggml_backend_load_all_from_path(g_lib_dir.c_str());
    llama_backend_init();
    g_backends = true;
}

// Looks for a graphics chip that can run a model. "ok <name>", "old <Vulkan version>" when Android's Vulkan is older than
// llama.cpp needs, or "none" when the driver can't do it. Its library is loaded only here, so a phone that never uses the
// graphics chip never touches the graphics driver.
JNIEXPORT jstring JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeGpu(JNIEnv *env, jobject) {
    std::lock_guard<std::mutex> hold(g_lock);
    if (g_gpu_answer.empty()) {
        const uint32_t v = vulkan_version();
        const std::string version = std::to_string((v >> 22) & 0x7f) + "." + std::to_string((v >> 12) & 0x3ff);
        LOG("Vulkan %s", version.c_str());
        if (v < ((1u << 22) | (2u << 12))) {
            g_gpu_answer = v == 0 ? "none" : "old " + version;
        } else {
            g_gpu_answer = "none";
            try {
                ggml_backend_load((g_lib_dir + "/libthunai-gpu.so").c_str());
                for (size_t i = 0; i < ggml_backend_dev_count() && !g_gpu; i++) {
                    ggml_backend_dev_t dev = ggml_backend_dev_get(i);
                    const auto type = ggml_backend_dev_type(dev);
                    if (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU) g_gpu = dev;
                }
                if (g_gpu) g_gpu_answer = std::string("ok ") + ggml_backend_dev_description(g_gpu);
            } catch (const std::exception &e) {
                LOG("no graphics chip: %s", e.what());
            }
        }
        LOG("graphics chip: %s", g_gpu_answer.c_str());
    }
    return env->NewStringUTF(g_gpu_answer.c_str());
}

// 0 when loaded, 1 when the file can't be read as a model, 2 when there isn't memory for the chat, 3 when the graphics chip couldn't take it.
JNIEXPORT jint JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeLoad(JNIEnv *env, jobject, jstring path, jint n_ctx, jint n_threads, jboolean gpu) {
    std::lock_guard<std::mutex> hold(g_lock);
    free_all();
    if (gpu && !g_gpu) return 3;
    // an empty list keeps the model off the graphics chip, also when its library is loaded
    ggml_backend_dev_t devices[] = {gpu ? g_gpu : nullptr, nullptr};
    llama_model_params mp = llama_model_default_params();
    mp.devices = devices;
    mp.n_gpu_layers = gpu ? 999 : 0;
    // smaller bites on the graphics chip: phones stop a job that keeps the screen waiting too long
    const uint32_t batch = gpu ? 128 : 512;
    try {
        g_model = llama_model_load_from_file(jstr(env, path).c_str(), mp);
        if (!g_model) return gpu ? 3 : 1;
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = (uint32_t) std::min<int>(n_ctx, llama_model_n_ctx_train(g_model));
        cp.n_batch = batch;
        cp.n_ubatch = batch;
        cp.n_threads = n_threads;
        cp.n_threads_batch = n_threads;
        g_ctx = llama_init_from_model(g_model, cp);
    } catch (const std::exception &e) {
        LOG("not loaded: %s", e.what());
    }
    if (!g_ctx) { free_all(); return gpu ? 3 : 2; }
    LOG("loaded on the %s, %d threads, context %u", gpu ? "graphics chip" : "processor", n_threads, llama_n_ctx(g_ctx));
    return 0;
}

// Reads the system text ahead of time, so the first question only has to read the question. 0 when done.
JNIEXPORT jint JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeWarm(JNIEnv *env, jobject, jbyteArray jsystem) {
    std::lock_guard<std::mutex> hold(g_lock);
    g_stop = false;
    if (!g_ctx) return -1;
    const std::string prompt = format_chat({"system"}, {jbytes(env, jsystem)}, false);
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    const int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    if (nt <= 0 || nt >= (int32_t) llama_n_ctx(g_ctx) / 2) return -3;
    tokens.resize(nt);
    size_t keep = 0;
    while (keep < g_seen.size() && keep < tokens.size() && g_seen[keep] == tokens[keep]) keep++;
    if (keep == tokens.size()) return 0;
    llama_memory_seq_rm(llama_get_memory(g_ctx), 0, (llama_pos) keep, -1);
    g_seen.resize(keep);
    if (!read_tokens(tokens, keep)) { forget_chat(); return -3; }
    return 0;
}

// Times the loaded model on a fixed text: reading it, then writing max_new pieces after it. Each part ends early after max_ms.
// With record, it keeps what it writes. Without, it writes that same text again and counts how often it would have picked the same piece,
// so both runs do the same work, and a graphics chip that calculates wrongly shows up.
// Returns {result, tokens read, ms reading, tokens written, ms writing, same picks}. result: 0 done, 1 stopped, -1 no model, -3 the model failed.
JNIEXPORT jlongArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeSpeed(
        JNIEnv *env, jobject, jbyteArray jsystem, jbyteArray jquestion, jint max_new, jlong max_ms, jboolean record) {
    std::lock_guard<std::mutex> hold(g_lock);
    g_stop = false;
    jlong out[6] = {-1, 0, 0, 0, 0, 0};
    auto give = [&]() {
        jlongArray a = env->NewLongArray(6);
        env->SetLongArrayRegion(a, 0, 6, out);
        return a;
    };
    if (!g_ctx) return give();
    const std::string prompt = format_chat({"system", "user"}, {jbytes(env, jsystem), jbytes(env, jquestion)});
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    const int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    out[0] = -3;
    if (nt < 2 || nt + max_new >= (int32_t) llama_n_ctx(g_ctx)) return give();
    tokens.resize(nt);
    auto failed = [&]() { out[0] = g_stop.load() ? 1 : -3; forget_chat(); return give(); };

    // a round that isn't timed: the first use reads the model from storage, and the graphics chip prepares its programs
    llama_batch_ext *batch = llama_batch_ext_init(g_ctx);
    forget_chat();
    const std::vector<llama_token> first(tokens.begin(), tokens.begin() + (long) std::min(tokens.size(), (size_t) llama_n_batch(g_ctx)));
    const bool warm = read_tokens(first, 0) && step_one(batch, tokens[0]) && most_likely() >= 0;
    forget_chat();
    if (!warm) { llama_batch_ext_free(batch); return failed(); }

    const int64_t t0 = now_ms();
    size_t read = 0;
    // in bites, so that a slow chip can be cut short
    while (read < tokens.size() && (read == 0 || now_ms() - t0 < max_ms)) {
        const size_t end = std::min(tokens.size(), read + llama_n_batch(g_ctx));
        const std::vector<llama_token> part(tokens.begin(), tokens.begin() + (long) end);
        if (!read_tokens(part, read)) { llama_batch_ext_free(batch); return failed(); }
        read = end;
    }
    out[1] = (jlong) read;
    out[2] = now_ms() - t0;
    if (read < tokens.size()) {
        // the same picks can only be compared after the same text
        forget_chat();
        llama_batch_ext_free(batch);
        out[0] = 0;
        return give();
    }

    if (record) g_test.clear();
    const int64_t t1 = now_ms();
    const int n = record ? (int) max_new : std::min((int) max_new, (int) g_test.size());
    bool ok = true;
    for (int i = 0; i < n && ok && (i == 0 || now_ms() - t1 < max_ms); i++) {
        const llama_token pick = most_likely();
        if (pick < 0 || g_stop.load()) { ok = false; break; }
        if (record) g_test.push_back(pick);
        if (pick == g_test[i]) out[5]++;
        ok = step_one(batch, g_test[i]);
        if (ok) out[3]++;
    }
    out[4] = now_ms() - t1;
    llama_batch_ext_free(batch);
    if (!ok) return failed();
    forget_chat();
    out[0] = 0;
    return give();
}

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeStop(JNIEnv *, jobject) { g_stop = true; }

JNIEXPORT void JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeUnload(JNIEnv *, jobject) {
    g_stop = true;
    std::lock_guard<std::mutex> hold(g_lock);
    free_all();
}

JNIEXPORT jstring JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeSystemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

// Writes an answer to the chat. Each piece of text goes to callback.piece(byte[]), which returns false to stop.
// Returns {result, prompt tokens, tokens reused, new tokens, ms reading, ms writing}.
// result: 0 done, 1 stopped, -1 no model, -2 the chat is too long for the model's memory, -3 the model failed.
JNIEXPORT jlongArray JNICALL Java_com_bspblueprint_aihelper_llm_Llm_nativeChat(
        JNIEnv *env, jobject, jobjectArray jroles, jobjectArray jtexts, jint max_new, jfloat temp, jobject callback) {
    std::lock_guard<std::mutex> hold(g_lock);
    g_stop = false;
    jlong out[6] = {-1, 0, 0, 0, 0, 0};
    auto give = [&]() {
        jlongArray a = env->NewLongArray(6);
        env->SetLongArrayRegion(a, 0, 6, out);
        return a;
    };
    if (!g_ctx) return give();

    std::vector<std::string> roles, texts;
    const jsize n = env->GetArrayLength(jroles);
    for (jsize i = 0; i < n; i++) {
        auto r = (jstring) env->GetObjectArrayElement(jroles, i);
        auto t = (jbyteArray) env->GetObjectArrayElement(jtexts, i);
        roles.push_back(jstr(env, r));
        texts.push_back(jbytes(env, t));
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(t);
    }
    const std::string prompt = format_chat(roles, texts);
    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(prompt.size() + 16);
    int32_t nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    if (nt < 0) {
        tokens.resize(-nt);
        nt = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), (int32_t) tokens.size(), true, true);
    }
    if (nt <= 0) { out[0] = -3; return give(); }
    tokens.resize(nt);
    out[1] = nt;
    const int n_ctx = (int) llama_n_ctx(g_ctx);
    if (nt + std::max(64, (int) max_new / 4) >= n_ctx) { out[0] = -2; return give(); }

    // keep what the model already read of this chat, and forget the rest
    size_t keep = 0;
    while (keep < g_seen.size() && keep < tokens.size() && g_seen[keep] == tokens[keep]) keep++;
    if (keep == tokens.size()) keep--;  // it must read at least one token to answer
    if (!llama_memory_seq_rm(llama_get_memory(g_ctx), 0, (llama_pos) keep, -1)) {
        llama_memory_clear(llama_get_memory(g_ctx), true);
        keep = 0;
    }
    g_seen.resize(keep);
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
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.1f, 0.0f, 0.0f));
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
    llama_batch_ext *batch = llama_batch_ext_init(g_ctx);
    int result = 0;
    char buf[256];
    for (int i = 0; i < max_new; i++) {
        if (g_stop.load()) { result = 1; break; }
        if ((int) g_seen.size() + 1 >= n_ctx) break;
        const llama_token tok = llama_sampler_sample(smpl, g_ctx, -1);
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
