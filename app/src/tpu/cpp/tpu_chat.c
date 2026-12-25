// Gemma 3 1B on the TPU of a Tensor G4, as a small program that is spoken to over a pipe. For the test APK only.
//
// Follows models/gemma3_g4/gemma3.c and hf2spm.py of pixel-tensor-npu (MIT, Copyright (c) 2026 xThr45hx, see g4/LICENSE): how the file is read, how the two
// programs in it are bound and run, and the arithmetic around them are theirs. New here: the pipe, the instructions that are read once and kept, stopping, and
// the tokenizer made on the phone.
//
// It runs in one of two ways: as a program of its own (main), started by the app, or inside a process of the app (tpu_inside.c).
//
// In:   "start <bytes>\n<text>"       reads the instructions that stand before every question, and keeps them
//       "ask <most tokens> <bytes>\n<text>"   one question, after the instructions
//       "stop\n"                      ends the answer that is being written
// Out:  "ready <key=value ...>", "started <key=value ...>", "piece <bytes>\n<text>\n", "done <key=value ...>", "error <text>" (it goes on), "failed <text>" (it ends)
#include "g4/g4_tflite.h"
#include "g4/json.h"
#include "g4/spm_bpe.h"

#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#define CTX 4096        // KV cache positions
#define BLK 128         // prefill block
#define WINDOW 512      // local (sliding-window) attention span
#define MASKED -100.f   // what the helpers put in blocked mask entries
#define DIM 1152
#define HEAD 256

// ---------- the pipe ----------

static int in_fd, out_fd;
static char in_buf[8192]; static size_t in_at, in_end;

static void put_all(const void *p, size_t n) {
  const char *c = p;
  while (n) { ssize_t k = write(out_fd, c, n); if (k < 0) { if (errno == EINTR) continue; _exit(3); } c += k; n -= (size_t)k; }
}
static void say(const char *fmt, ...) {
  char s[1200]; va_list a; va_start(a, fmt); int n = vsnprintf(s, sizeof s - 1, fmt, a); va_end(a);
  if (n < 0) return;
  if (n > (int)sizeof s - 2) n = (int)sizeof s - 2;
  for (int i = 0; i < n; i++) if (s[i] == '\n') s[i] = ' ';
  s[n++] = '\n'; put_all(s, (size_t)n);
}
// 1: a byte, 0: nothing there (only when not waiting), -1: the other side is gone
static int get_byte(char *c, int waiting) {
  while (in_at == in_end) {
    if (!waiting) { struct pollfd p = { in_fd, POLLIN, 0 }; if (poll(&p, 1, 0) <= 0) return 0; }
    ssize_t k = read(in_fd, in_buf, sizeof in_buf); if (k < 0 && errno == EINTR) continue;
    if (k <= 0) return -1;
    in_at = 0; in_end = (size_t)k;
  }
  *c = in_buf[in_at++]; return 1;
}
static int get_line(char *s, size_t cap) {
  size_t n = 0; char c;
  for (;;) { if (get_byte(&c, 1) < 0) return -1; if (c == '\n') break; if (n + 1 < cap) s[n++] = c; }
  s[n] = 0; return 0;
}
static char *get_text(size_t n) {
  char *t = malloc(n + 1); if (!t) return NULL;
  for (size_t i = 0; i < n; i++) if (get_byte(&t[i], 1) < 0) { free(t); return NULL; }
  t[n] = 0; return t;
}
// Something came while an answer is being written: only "stop" can. True when the answer should end.
static int told_to_stop(void) {
  char c; int r = get_byte(&c, 0); if (!r) return 0;
  if (r < 0) return 1;
  in_at--; char l[32]; return get_line(l, sizeof l) || !strcmp(l, "stop");
}

// ---------- the tokenizer: the Hugging Face one in the model's file, as the SentencePiece file that spm_bpe.c reads (hf2spm.py in C) ----------

typedef struct { uint8_t *b; size_t n, cap; } bytes;
static void add(bytes *o, const void *p, size_t n) {
  if (o->n + n > o->cap) { o->cap = (o->n + n) * 2; o->b = realloc(o->b, o->cap); if (!o->b) abort(); }
  memcpy(o->b + o->n, p, n); o->n += n;
}
static void add_varint(bytes *o, uint64_t v) { do { uint8_t c = v & 0x7f; v >>= 7; if (v) c |= 0x80; add(o, &c, 1); } while (v); }
static void add_int(bytes *o, int field, uint64_t v) { add_varint(o, (uint64_t)field << 3); add_varint(o, v); }
static void add_part(bytes *o, int field, const void *p, size_t n) { add_varint(o, (uint64_t)field << 3 | 2); add_varint(o, n); add(o, p, n); }

typedef struct { const char *s; size_t n; } str;
static uint32_t hash(const char *s, size_t n) { uint32_t h = 2166136261u; for (size_t i = 0; i < n; i++) { h ^= (uint8_t)s[i]; h *= 16777619u; } return h; }
static int same(str a, const char *s, size_t n) { return a.n == n && !memcmp(a.s, s, n); }
static int is(str a, const char *s) { return same(a, s, strlen(s)); }

static int tokenizer_from(const jval *j, bytes *out) {
  const jval *m = json_get(j, "model"), *vocab = json_get(m, "vocab"), *merges = json_get(m, "merges"), *added = json_get(j, "added_tokens");
  if (!vocab || vocab->t != J_OBJ || !vocab->n || !merges || merges->t != J_ARR || strcmp(json_str(json_get(m, "type"), ""), "BPE")) return -1;
  const int n = vocab->n; const char *unk = json_str(json_get(m, "unk_token"), "");
  str *inv = calloc((size_t)n, sizeof *inv); int *rank = malloc(sizeof *rank * (size_t)n); uint8_t *special = calloc((size_t)n, 1);
  uint32_t mask = 1; while (mask < (uint32_t)n * 2) mask <<= 1;
  int32_t *ht = malloc(sizeof *ht * mask); if (!inv || !rank || !special || !ht) return -1;
  memset(ht, 0xff, sizeof *ht * mask); mask--;
  int bad = 0;
  for (int i = 0; i < n; i++) rank[i] = -1;
  for (int i = 0; i < n; i++) {
    const int id = (int)json_num(vocab->items[i], -1); if (id < 0 || id >= n || inv[id].s) { bad = 1; break; }
    inv[id] = (str){ vocab->keys[i], strlen(vocab->keys[i]) };
    uint32_t h = hash(inv[id].s, inv[id].n) & mask; while (ht[h] >= 0) h = (h + 1) & mask;
    ht[h] = id;
  }
  // merges are in the order of their score: a piece's score is minus the place of the first merge that makes it
  char *ab = NULL; size_t cap = 0;
  for (int r = 0; r < merges->n && !bad; r++) {
    const jval *g = merges->items[r]; str a, b;
    if (g->t == J_STR) { const char *sp = strchr(g->str, ' '); if (!sp) { bad = 1; break; } a = (str){ g->str, (size_t)(sp - g->str) }; b = (str){ sp + 1, strlen(sp + 1) }; }
    else { const char *x = json_str(json_at(g, 0), NULL), *y = json_str(json_at(g, 1), NULL); if (!x || !y) { bad = 1; break; } a = (str){ x, strlen(x) }; b = (str){ y, strlen(y) }; }
    if (a.n + b.n > cap) { cap = (a.n + b.n) * 2; ab = realloc(ab, cap); if (!ab) abort(); }
    memcpy(ab, a.s, a.n); memcpy(ab + a.n, b.s, b.n);
    for (uint32_t h = hash(ab, a.n + b.n) & mask; ht[h] >= 0; h = (h + 1) & mask) if (same(inv[ht[h]], ab, a.n + b.n)) { if (rank[ht[h]] < 0) rank[ht[h]] = r; break; }
  }
  free(ab);
  int bos = -1, eos = -1, uid = 0;
  for (int i = 0; added && i < added->n && !bad; i++) {
    const int id = (int)json_num(json_get(added->items[i], "id"), -1); const char *c = json_str(json_get(added->items[i], "content"), "");
    if (id >= 0 && id < n) special[id] = 1;
    if (!strcmp(c, "<bos>")) bos = id; else if (!strcmp(c, "<eos>")) eos = id;
    if (!strcmp(c, unk)) uid = id;
  }
  if (bos < 0 || eos < 0) bad = 1;
  bytes p = { 0 };
  for (int i = 0; i < n && !bad; i++) {
    const str s = inv[i]; int ty = 1;
    if (special[i]) ty = is(s, unk) ? 2 : is(s, "<pad>") || is(s, "<eos>") || is(s, "<bos>") ? 3 : 4;
    else if (s.n == 6 && !memcmp(s.s, "<0x", 3) && s.s[5] == '>') ty = 6;
    size_t chars = 0; for (size_t k = 0; k < s.n; k++) chars += ((uint8_t)s.s[k] & 0xC0) != 0x80;
    const float score = rank[i] >= 0 ? -(float)rank[i] : ty == 1 && chars == 1 ? 0.f : -1e9f;
    p.n = 0; add_part(&p, 1, s.s, s.n); add_varint(&p, 2 << 3 | 5); add(&p, &score, 4); add_int(&p, 3, (uint64_t)ty);
    add_part(out, 1, p.b, p.n);
  }
  p.n = 0; add_int(&p, 3, 2); add_int(&p, 35, json_num(json_get(m, "byte_fallback"), 0) != 0); add_int(&p, 40, (uint64_t)uid); add_int(&p, 41, (uint64_t)bos); add_int(&p, 42, (uint64_t)eos);
  add_part(out, 2, p.b, p.n);
  p.n = 0; add_part(&p, 1, "identity", 8); add_int(&p, 3, 0); add_int(&p, 5, 1);
  add_part(out, 3, p.b, p.n);
  free(p.b); free(inv); free(rank); free(special); free(ht);
  return bad ? -1 : 0;
}

// Finds the packed tokenizer in the model's file and writes it to PATH, unless it is there already.
static int make_tokenizer(const uint8_t *f, size_t n, const char *path) {
  if (!access(path, R_OK)) return 0;
  for (size_t i = 0; i + 10 < n; i += 0x4000) {            // a section: its size unpacked, then a zlib stream
    uint64_t size; memcpy(&size, f + i, 8);
    if (f[i + 8] != 0x78 || (f[i + 9] != 0x01 && f[i + 9] != 0x9c && f[i + 9] != 0xda) || size <= 100 || size >= 1u << 28) continue;
    char *t = malloc(size); if (!t) return -1;
    z_stream z = { 0 }; if (inflateInit(&z) != Z_OK) { free(t); return -1; }
    z.next_in = (Bytef *)(f + i + 8); z.avail_in = (uInt)(n - i - 8 > 1u << 30 ? 1u << 30 : n - i - 8); z.next_out = (Bytef *)t; z.avail_out = (uInt)size;
    const int r = inflate(&z, Z_FINISH); const size_t got = z.total_out; inflateEnd(&z);
    if ((r == Z_STREAM_END || r == Z_BUF_ERROR || r == Z_OK) && got == size) {
      jval *j = json_parse(t, got); bytes o = { 0 };
      const int ok = j && !tokenizer_from(j, &o); json_free(j); free(t);
      if (ok) {
        char part[1024]; snprintf(part, sizeof part, "%s.part", path);
        FILE *w = fopen(part, "wb"); const int written = w && fwrite(o.b, 1, o.n, w) == o.n; if (w && fclose(w)) { free(o.b); return -1; }
        free(o.b); return written && !rename(part, path) ? 0 : -1;
      }
      free(o.b); continue;
    }
    free(t);
  }
  errno = 0; return -1;
}

// ---------- the model (gemma3.c) ----------

enum { EMB, MASK_G, MASK_L, COS, SIN, LCOS, LSIN, LOGITS, NROLE };
static const char *const role_name[NROLE] = { "embeddings", "mask_global", "mask_local", "pos_emb_cos", "pos_emb_sin", "pos_emb_local_cos", "pos_emb_local_sin", "logits" };
typedef struct {
  g4_model *m; const g4_info *info;
  g4_buf *in[G4_MAX_IO], *out[G4_MAX_IO];
  float *io[NROLE];                       // inputs/outputs by role
  g4_buf *rb[NROLE];
  float *slice_k[64], *slice_v[64];       // per layer
  g4_buf *sb[128]; int nsb;               // the K/V slice outputs
} prog;

static g4_dev *D;
static g4_buf *KC[64], *VC[64];           // KV cache per layer
static int L;                             // layers
static prog P[2];                         // prefill, decode
static const int8_t *emb_q; static const float *emb_s; static int vocab, emb_bits = 8;   // int8 or packed int4 (low nibble first)
static double inv_g[HEAD / 2], inv_l[HEAD / 2];
static char why[512];                     // what went wrong last

static int bad(const char *fmt, ...) { va_list a; va_start(a, fmt); vsnprintf(why, sizeof why, fmt, a); va_end(a); return -1; }
static const char *strip(const char *n, const char *pfx) { size_t k = strlen(pfx); return strncmp(n, pfx, k) ? n : n + k; }

// map a program's tensors: KV cache inputs onto the shared buffers, the rest by role or layer
static int bind_io(prog *p, const char *pfx) {
  const g4_info *I = p->info;
  for (int k = 0; k < I->nin; k++) {
    const char *n = strip(I->in[k].name, pfx); int l;
    if (sscanf(n, "kv_cache_k_%d", &l) == 1 || sscanf(n, "kv_cache_v_%d", &l) == 1) {
      if (l < 0 || l >= 64) return bad("%s: more layers than expected", n);
      g4_buf **c = n[9] == 'k' ? &KC[l] : &VC[l];
      if (*c && (*c)->size != I->in[k].size) return bad("%s: cache size differs between prefill and decode", n);
      if (!*c && !(*c = g4_alloc_uncached(D, I->in[k].size))) return bad("no memory for the TPU: %s", g4_last_error(D));
      if (l >= L) L = l + 1;
      p->in[k] = *c; continue;
    }
    if (!(p->in[k] = g4_alloc(D, I->in[k].size))) return bad("no memory for the TPU: %s", g4_last_error(D));
    for (int r = 0; r < NROLE; r++) if (!strcmp(n, role_name[r])) { p->io[r] = p->in[k]->host; p->rb[r] = p->in[k]; }
  }
  for (int k = 0; k < I->nout; k++) {
    if (!(p->out[k] = g4_alloc(D, I->out[k].size))) return bad("no memory for the TPU: %s", g4_last_error(D));
    char n[64]; snprintf(n, sizeof n, "%s", strip(I->out[k].name, pfx));
    char *o = strstr(n, "_output"); if (o) *o = 0;
    int l;
    if (sscanf(n, "kv_slice_k_%d", &l) == 1 && l >= 0 && l < 64) p->slice_k[l] = p->out[k]->host;
    else if (sscanf(n, "kv_slice_v_%d", &l) == 1 && l >= 0 && l < 64) p->slice_v[l] = p->out[k]->host;
    else for (int r = 0; r < NROLE; r++) if (!strcmp(n, role_name[r])) { p->io[r] = p->out[k]->host; p->rb[r] = p->out[k]; }
    if (strncmp(n, "kv_slice_", 9) == 0 && p->nsb < 128) p->sb[p->nsb++] = p->out[k];
  }
  for (int r = 0; r < LOGITS; r++) if (!p->io[r]) return bad("%s has no input %s", pfx, role_name[r]);
  return 0;
}

static void embed(float *dst, int tok) {
  float s = emb_s[tok] * sqrtf((float)DIM);
  if (emb_bits == 4) {
    const uint8_t *b = (const uint8_t *)emb_q + (size_t)tok * (DIM / 2);
    for (int i = 0; i < DIM; i++) dst[i] = ((int)((b[i >> 1] >> ((i & 1) * 4)) & 15) ^ 8) * s - 8 * s;
    return;
  }
  const int8_t *q = emb_q + (size_t)tok * DIM;
  for (int i = 0; i < DIM; i++) dst[i] = q[i] * s;
}

static void rope(prog *p, int row, int pos) {
  float *c = p->io[COS] + row * HEAD, *s = p->io[SIN] + row * HEAD, *lc = p->io[LCOS] + row * HEAD, *ls = p->io[LSIN] + row * HEAD;
  for (int i = 0; i < HEAD / 2; i++) {
    double a = pos * inv_g[i], b = pos * inv_l[i];
    c[i] = c[i + HEAD / 2] = (float)cos(a); s[i] = s[i + HEAD / 2] = (float)sin(a);
    lc[i] = lc[i + HEAD / 2] = (float)cos(b); ls[i] = ls[i + HEAD / 2] = (float)sin(b);
  }
}

// mask rows for the queries at POS..POS+N-1 (WIDTH = CTX + block): the cache before POS, and the block causally
static void mask_rows(prog *p, int pos, int n, int rows) {
  int w = CTX + rows;
  for (int r = 0; r < rows; r++) {
    float *g = p->io[MASK_G] + (size_t)r * w, *l = p->io[MASK_L] + (size_t)r * w; int q = pos + r, lo = q - (WINDOW - 1);
    for (int j = 0; j < CTX; j++) { g[j] = j < pos ? 0.f : MASKED; l[j] = j < pos && j >= lo ? 0.f : MASKED; }
    for (int j = 0; j < rows; j++) g[CTX + j] = l[CTX + j] = r < n && j <= r ? 0.f : MASKED;
  }
}

// write the K/V rows of the block's first N tokens (block width ROWS) into the cache at POS. The cache is float or int8 (told
// by its size); int8 rows are copied as they are, since a layer's rows and cache share one scale.
static int cache_update(prog *p, int pos, int n, int rows) {
  for (int l = 0; l < L; l++) {
    if (!p->slice_k[l] || !p->slice_v[l]) continue;
    size_t ek = KC[l]->size / ((size_t)CTX * HEAD), ev = VC[l]->size / ((size_t)CTX * HEAD);
    if ((ek != 1 && ek != 4) || (ev != 1 && ev != 4)) return bad("layer %d: cache of %zu / %zu bytes per value", l, ek, ev);
    uint8_t *k = KC[l]->host, *v = VC[l]->host; const uint8_t *sk = (const uint8_t *)p->slice_k[l], *sv = (const uint8_t *)p->slice_v[l];
    memcpy(k + ek * pos * HEAD, sk, ek * HEAD * n);
    g4_flush_range(KC[l], ek * pos * HEAD, ek * HEAD * n);
    for (int d = 0; d < HEAD; d++) {
      memcpy(v + ev * ((size_t)d * CTX + pos), sv + ev * ((size_t)d * rows), ev * n);
      g4_flush_range(VC[l], ev * ((size_t)d * CTX + pos), ev * n);
    }
  }
  return 0;
}

static double t_tpu;                      // the time the TPU worked, in ms
static int run(prog *p) {
  for (int r = 0; r < LOGITS; r++) g4_flush(p->rb[r]);
  double t0 = g4_now_ms(); int r = g4_run(D, p->m, p->in, p->out); t_tpu += g4_now_ms() - t0;
  for (int i = 0; i < p->nsb; i++) g4_invalidate(p->sb[i]);
  if (p->rb[LOGITS]) g4_invalidate(p->rb[LOGITS]);
  return r ? bad("the TPU stopped: %s", g4_last_error(D)) : 0;
}

#ifdef TPU_PRETEND
static int pretend; static const float *pretend_feed(const int32_t *tok, int n, int *pos);
#endif

// feed TOK[0..N-1] at *POS; the last one through decode. Returns the logits for what follows.
static const float *feed(const int32_t *tok, int n, int *pos) {
#ifdef TPU_PRETEND
  if (pretend) return pretend_feed(tok, n, pos);
#endif
  for (int done = 0; done < n - 1; ) {
    int k = n - 1 - done; if (k > BLK) k = BLK;
    // the program always writes BLK positions into its masks, so a block may not reach over the end of the cache
    prog *p = &P[0];
    for (int i = 0; i < BLK; i++) { embed(p->io[EMB] + (size_t)i * DIM, i < k ? tok[done + i] : 0); rope(p, i, *pos + i); }
    mask_rows(p, *pos, k, BLK);
    if (run(p) || cache_update(p, *pos, k, BLK)) return NULL;
    *pos += k; done += k;
  }
  prog *p = &P[1];
  embed(p->io[EMB], tok[n - 1]); rope(p, 0, *pos); mask_rows(p, *pos, 1, 1);
  if (run(p) || cache_update(p, *pos, 1, 1)) return NULL;
  ++*pos;
  return p->io[LOGITS];
}

// always the likeliest word, so that the same question gets the same answer; -1 when the TPU gave no numbers
static int likeliest(const float *lg) {
  int best = -1;
  for (int i = 0; i < vocab; i++) if (lg[i] == lg[i] && (best < 0 || lg[i] > lg[best])) best = i;
  return best;
}

// the embedder's [vocab, DIM] table: INT8 (9) or INT4 (17)
static int find_table(const void *tfl, size_t n, g4_tfl_tensor *t) {
  if (!g4_tfl_find_const(tfl, n, 0, 9, 2, t) && t->shape[1] == DIM) return 8;
  if (!g4_tfl_find_const(tfl, n, 0, 17, 2, t) && t->shape[1] == DIM && t->size >= (size_t)t->shape[0] * DIM / 2) return 4;
  return 0;
}
static int find_embedder(const uint8_t *f, size_t n, g4_tfl_tensor *t) {
  for (size_t o = 0; o + 8 < n; o += 16) if (!memcmp(f + o + 4, "TFL3", 4)) { int b = find_table(f + o, n - o, t); if (b) return b; }
  return 0;
}

// Load the TPU programs: one tflite with both (weights as external segments, shared), or one tflite per entry point whose DGC0 carries its own weights.
static int load_programs(const uint8_t *f, size_t n) {
  for (size_t o = 0; o + 8 < n; o += 16) {
    if (memcmp(f + o + 4, "TFL3", 4)) continue;
    static g4_tfl_prog tp[4]; size_t sz; g4_buf *all = NULL;
    for (sz = 16; o + sz + 8 < n && memcmp(f + o + sz + 4, "TFL3", 4); ) sz += 16;
    if (o + sz + 8 >= n) sz = n - o;
    int np = g4_tfl_programs(f + o, n - o, 0, tp, 4); if (np <= 0) continue;
    if (tp[0].ndgc < 8 || (!tp[0].n_ext && tp[0].ndgc < 65536)) continue;   // the DISPATCH_OP wrapper
    if (tp[0].n_ext) {
      all = g4_alloc_param(D, sz); if (!all) return bad("not enough memory for the model (%zu MB): %s", sz >> 20, g4_last_error(D));
      memcpy(all->host, f + o, sz); g4_flush(all);
      np = g4_tfl_programs(all->host, sz, all->va, tp, 4);
    }
    for (int i = 0; i < np; i++) {
      g4_model *m = tp[i].n_ext ? g4_load_ext(D, tp[i].dgc, tp[i].ndgc, tp[i].ext_va, tp[i].n_ext) : g4_load(D, tp[i].dgc, tp[i].ndgc);
      if (!m) return bad("the TPU didn't take the model (%s): %s", tp[i].name, g4_last_error(D));
      const g4_info *I = g4_model_info(m); int dec = strncmp(I->in[0].name, "decode_", 7) == 0;
      P[dec].m = m; P[dec].info = I;
      if (bind_io(&P[dec], dec ? "decode_" : "prefill_128_")) return -1;
    }
    if (all) g4_params_done(D, all);
  }
  return P[0].m && P[1].m && P[1].io[LOGITS] ? 0 : bad("the file has no program for this TPU");
}

// ---------- talking ----------

static spm *sp; static int bos, eos, eot = -1;
static int32_t tok[CTX + 8];
static int kept;                          // positions that the instructions take

// reads TEXT after the first *POS positions; NULL with WHY when that can't be done. *N gets the tokens.
static const float *read_text(const char *text, int *pos, int *n) {
  int k = 0; if (!*pos) tok[k++] = bos;
  const int m = spm_encode(sp, text, (int)strlen(text), tok + k, CTX - k);
  // a block is always BLK wide, also when less is asked of it
  if (*pos + k + m + BLK >= CTX) { bad("too long: %d tokens, and there is room for %d", m, CTX - BLK - *pos - k); return NULL; }
  *n = k + m;
  for (int i = 0; i < *n; i++) if (tok[i] < 0 || tok[i] >= vocab) { bad("too long: a word that the model doesn't have"); return NULL; }
  return feed(tok, *n, pos);
}

static int start(const char *instructions) {
  char *t = malloc(strlen(instructions) + 64); if (!t) return bad("out of memory");
  sprintf(t, "<start_of_turn>user\n%s\n\n", instructions);
  int pos = 0, n = 0; const double t0 = g4_now_ms(); const float *lg = read_text(t, &pos, &n); free(t);
  if (!lg) return -1;
  if (likeliest(lg) < 0) return bad("the TPU gave back no numbers");
  kept = pos; say("started tokens=%d ms=%.0f", n, g4_now_ms() - t0); return 0;
}

// 0: answered, 1: this question couldn't be, but the next one can, -1: the TPU is gone
static int answer(const char *q, int most) {
  char *t = malloc(strlen(q) + 128); if (!t) return bad("out of memory");
  sprintf(t, "%s%s<end_of_turn>\n<start_of_turn>model\n", kept ? "" : "<start_of_turn>user\n", q);
  int pos = kept, n = 0; const double t0 = g4_now_ms(); t_tpu = 0; why[0] = 0;
  const float *lg = read_text(t, &pos, &n); free(t);
  if (!lg) return strncmp(why, "too long", 8) ? -1 : 1;
  const double t1 = g4_now_ms(); int out = 0; const char *end = "end";
  for (;;) {
    const int k = likeliest(lg); if (k < 0) return bad("the TPU gave back no numbers");
    if (k == eot || k == eos) break;
    char s[256]; const int l = spm_decode(sp, k, s, sizeof s);
    if (l > 0) { char h[32]; const int hn = snprintf(h, sizeof h, "piece %d\n", l); put_all(h, (size_t)hn); put_all(s, (size_t)l); put_all("\n", 1); }
    out++;
    if (out >= most || pos >= CTX - 1) { end = "long"; break; }
    if (told_to_stop()) { end = "stopped"; break; }
    if (!(lg = feed(&k, 1, &pos))) return -1;
  }
  say("done prompt=%d read_ms=%.1f tokens=%d write_ms=%.1f tpu_ms=%.1f end=%s", n, t1 - t0, out, g4_now_ms() - t1, t_tpu, end);
  return 0;
}

int tpu_chat(int in, int out, const char *model, const char *tokenizer, const char *pretending) {
  in_fd = in; out_fd = out; signal(SIGPIPE, SIG_IGN);
  const double t0 = g4_now_ms();
  const int fd = open(model, O_RDONLY | O_CLOEXEC); struct stat st;
  if (fd < 0 || fstat(fd, &st) || st.st_size < 1024) { say("failed the model's file can't be read: %s", strerror(errno)); return 1; }
  const size_t n = (size_t)st.st_size; const uint8_t *f = mmap(NULL, n, PROT_READ, MAP_PRIVATE, fd, 0);
  if (f == MAP_FAILED) { say("failed the model's file can't be opened: %s", strerror(errno)); return 1; }
  if (memcmp(f, "LITERTLM", 8)) { say("failed the file isn't a model"); return 1; }
  if (make_tokenizer(f, n, tokenizer) || !(sp = spm_load(tokenizer))) { say("failed the tokenizer couldn't be made%s%s", errno ? ": " : "", errno ? strerror(errno) : ""); return 1; }
  bos = spm_bos(sp); eos = spm_eos(sp);
  { int32_t t[4]; if (spm_encode(sp, "<end_of_turn>", 13, t, 4) == 1) eot = t[0]; }
  const double t1 = g4_now_ms();
#ifdef TPU_PRETEND
  pretend = pretending && *pretending; vocab = spm_size(sp);
  if (pretend && !strcmp(pretending, "open")) { setenv("G4_TRANSPORT", "tachyon", 1); say(g4_open() ? "failed there is a TPU" : "failed the TPU didn't start"); return 1; }
  if (pretend) goto ready;
#else
  (void)pretending;
#endif
  g4_tfl_tensor E;
  if (!(emb_bits = find_embedder(f, n, &E)) || E.nscale != E.shape[0]) { say("failed the file isn't Gemma 3 1B for a Tensor G4"); return 1; }
  emb_q = E.data; emb_s = E.scale; vocab = E.shape[0];
  madvise((void *)((uintptr_t)E.data & ~(uintptr_t)4095), E.size, MADV_WILLNEED);
  for (int i = 0; i < HEAD / 2; i++) { inv_g[i] = pow(1e6, -2.0 * i / HEAD); inv_l[i] = pow(1e4, -2.0 * i / HEAD); }

  // Google's service, which every app may use, and never the device itself. The power levels are the ones that Google's own Gemma runtime asks for:
  // with the library's lower ones it wrote at a quarter of the speed.
  setenv("G4_TRANSPORT", "tachyon", 1); setenv("G4_WL_TPU", "6", 0); setenv("G4_WL_MEM", "6", 0); setenv("G4_PSTATE", "6", 0);
  say("step opening the TPU");
  if (!(D = g4_open())) { say("failed the TPU didn't start"); return 1; }
  say("step loading the model onto the TPU");
  if (load_programs(f, n)) { say("failed %s", why); return 1; }
#ifdef TPU_PRETEND
ready:
#endif
  say("ready pid=%d tokenizer_ms=%.0f load_ms=%.0f layers=%d vocab=%d embedder=int%d", (int)getpid(), t1 - t0, g4_now_ms() - t1, L, vocab, emb_bits);

  char l[128];
  while (!get_line(l, sizeof l)) {
    int most; size_t len; char *t;
    if (sscanf(l, "start %zu", &len) == 1 && len < 1u << 20) {
      if (!(t = get_text(len))) break;
      kept = 0; const int r = start(t); free(t); if (r) { say("failed %s", why); return 1; }
    } else if (sscanf(l, "ask %d %zu", &most, &len) == 2 && len < 1u << 20) {
      if (!(t = get_text(len))) break;
      const int r = answer(t, most); free(t);
      if (r > 0) say("error %s", why);
      else if (r < 0) { say("failed %s", why); return 1; }
    } else if (strcmp(l, "stop")) { say("failed an unknown request"); return 1; }
  }
  if (D) g4_close(D);
  return 0;
}

#ifdef TPU_PRETEND
// For the test phones on GitHub, which have no TPU: answers every question with the question's own words, so that everything around the TPU can be tested.
static const float *pretend_feed(const int32_t *t, int n, int *pos) {
  static float *lg; static int32_t heard[CTX]; static int nh, at;
  if (!lg) lg = calloc((size_t)vocab, sizeof *lg);
  if (n > 1) { nh = at = 0; for (int i = 0; i < n && t[i] != eot; i++) heard[nh++] = t[i]; }
  *pos += n; usleep(n > 1 ? 20000 : 3000);
  memset(lg, 0, sizeof *lg * (size_t)vocab); lg[at < nh ? heard[at++] : eot] = 1; return lg;
}
#endif
