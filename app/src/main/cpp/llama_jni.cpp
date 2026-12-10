#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "DeviceFitLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

double now_ms() {
    using namespace std::chrono;
    return duration<double, std::milli>(steady_clock::now().time_since_epoch()).count();
}

void throw_io(JNIEnv * env, const char * message) {
    jclass clazz = env->FindClass("java/io/IOException");
    if (clazz != nullptr) {
        env->ThrowNew(clazz, message);
    }
}

// 固定一段英文语料，只用于衡量 prompt 处理速度；内容本身不影响吞吐。
const char * kPromptText =
        "DeviceFit measures prompt processing and token generation on the local CPU. "
        "The quick brown fox jumps over the lazy dog while the small model writes a short reply. "
        "Numbers, punctuation and repeated sentences make the token sequence more realistic. ";

struct RoundMetrics {
    double pp_tok_per_sec;
    double tg_tok_per_sec;
    double ttft_ms;
};

// 读取当前进程 RSS（MB）。长序列生成期间按阶段采样，用来观察内存走势。
// 读不到（ROM 限制 /proc）返回 -1。
double read_rss_mb() {
    FILE * f = std::fopen("/proc/self/status", "r");
    if (f == nullptr) {
        return -1.0;
    }
    char line[256];
    double mb = -1.0;
    while (std::fgets(line, sizeof(line), f) != nullptr) {
        if (std::strncmp(line, "VmRSS:", 6) == 0) {
            long kb = 0;
            if (std::sscanf(line + 6, "%ld", &kb) == 1 && kb > 0) {
                mb = static_cast<double>(kb) / 1024.0;
            }
            break;
        }
    }
    std::fclose(f);
    return mb;
}

}  // namespace

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_devicefit_app_LlamaBenchmark_nativeBenchmark(
        JNIEnv * env, jobject /* thiz */, jstring j_path, jint j_threads,
        jint j_pp_tokens, jint j_tg_tokens, jint j_rounds) {
    const char * path_chars = env->GetStringUTFChars(j_path, nullptr);
    if (path_chars == nullptr) {
        throw_io(env, "无法读取模型路径");
        return nullptr;
    }
    const std::string path(path_chars);
    env->ReleaseStringUTFChars(j_path, path_chars);

    const int threads = std::max(1, static_cast<int>(j_threads));
    const int pp_tokens = std::max(8, static_cast<int>(j_pp_tokens));
    const int tg_tokens = std::max(1, static_cast<int>(j_tg_tokens));
    const int rounds = std::max(1, std::min(10, static_cast<int>(j_rounds)));

    llama_backend_init();

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;  // 纯 CPU，避免任何 GPU 后端参与。

    const double load_start = now_ms();
    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    const double load_ms = now_ms() - load_start;
    if (model == nullptr) {
        LOGE("model load failed: %s", path.c_str());
        llama_backend_free();
        throw_io(env, "llama.cpp 加载模型失败（文件损坏或内存不足）");
        return nullptr;
    }

    // 语料只分词一次，多轮复用，减少无关开销。
    const llama_vocab * vocab = llama_model_get_vocab(model);
    std::vector<llama_token> base(1024);
    int32_t n_base = llama_tokenize(
            vocab, kPromptText, static_cast<int32_t>(std::strlen(kPromptText)),
            base.data(), static_cast<int32_t>(base.size()), true, false);
    if (n_base < 0) {
        base.resize(static_cast<size_t>(-n_base));
        n_base = llama_tokenize(
                vocab, kPromptText, static_cast<int32_t>(std::strlen(kPromptText)),
                base.data(), static_cast<int32_t>(base.size()), true, false);
    }
    if (n_base <= 0) {
        llama_model_free(model);
        llama_backend_free();
        throw_io(env, "分词失败");
        return nullptr;
    }
    base.resize(static_cast<size_t>(n_base));

    std::vector<llama_token> prompt;
    prompt.reserve(static_cast<size_t>(pp_tokens));
    while (static_cast<int>(prompt.size()) < pp_tokens) {
        const size_t take = std::min(
                base.size(), static_cast<size_t>(pp_tokens) - prompt.size());
        prompt.insert(prompt.end(), base.begin(), base.begin() + take);
    }

    std::vector<RoundMetrics> metrics;
    metrics.reserve(static_cast<size_t>(rounds));

    for (int r = 0; r < rounds; ++r) {
        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = 512;
        cparams.n_batch = std::max(32, pp_tokens);
        cparams.n_ubatch = cparams.n_batch;
        cparams.n_threads = threads;
        cparams.n_threads_batch = threads;
        cparams.no_perf = true;

        llama_context * ctx = llama_init_from_model(model, cparams);
        if (ctx == nullptr) {
            LOGE("ctx init failed round %d", r);
            break;
        }

        // 首 token 延迟 = 整段 prompt 的 prefill 时间。
        const double prefill_start = now_ms();
        llama_batch batch = llama_batch_get_one(
                prompt.data(), static_cast<int32_t>(prompt.size()));
        const int32_t rc = llama_decode(ctx, batch);
        const double ttft_ms = now_ms() - prefill_start;
        if (rc != 0) {
            LOGE("prefill decode failed round %d: %d", r, rc);
            llama_free(ctx);
            break;
        }

        llama_sampler * sampler = llama_sampler_chain_init(
                llama_sampler_chain_default_params());
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
        llama_token token = llama_sampler_sample(sampler, ctx, -1);

        const double gen_start = now_ms();
        int generated = 0;
        for (int i = 0; i < tg_tokens; ++i) {
            llama_batch one = llama_batch_get_one(&token, 1);
            if (llama_decode(ctx, one) != 0) {
                break;
            }
            ++generated;
            token = llama_sampler_sample(sampler, ctx, -1);
        }
        const double gen_ms = now_ms() - gen_start;

        const double pp_seconds = ttft_ms / 1000.0;
        const double tg_seconds = gen_ms / 1000.0;
        RoundMetrics m;
        m.pp_tok_per_sec = pp_seconds > 0.0 ? pp_tokens / pp_seconds : 0.0;
        m.tg_tok_per_sec = (generated > 0 && tg_seconds > 0.0)
                ? generated / tg_seconds : 0.0;
        m.ttft_ms = ttft_ms;
        metrics.push_back(m);

        LOGI("round %d/%d pp=%.2f t/s tg=%.2f t/s ttft=%.0f ms",
             r + 1, rounds, m.pp_tok_per_sec, m.tg_tok_per_sec, m.ttft_ms);

        llama_sampler_free(sampler);
        llama_free(ctx);
    }

    llama_model_free(model);
    llama_backend_free();

    if (metrics.empty()) {
        throw_io(env, "所有轮次都失败（内存不足或上下文不兼容）");
        return nullptr;
    }

    // 返回布局：[load_ms, n_rounds, r1_pp, r1_tg, r1_ttft, ...]
    const jsize out_len = 2 + static_cast<jsize>(metrics.size()) * 3;
    jdoubleArray out = env->NewDoubleArray(out_len);
    if (out == nullptr) {
        return nullptr;
    }
    std::vector<double> result;
    result.reserve(static_cast<size_t>(out_len));
    result.push_back(load_ms);
    result.push_back(static_cast<double>(metrics.size()));
    for (const RoundMetrics & m : metrics) {
        result.push_back(m.pp_tok_per_sec);
        result.push_back(m.tg_tok_per_sec);
        result.push_back(m.ttft_ms);
    }
    env->SetDoubleArrayRegion(out, 0, out_len, result.data());
    return out;
}

// 长序列压力测试：固定的 2048 上下文，先 prefill，再连续生成较长序列，
// 期间按阶段记录生成速度与进程 RSS，用来观察降频与内存增长。
// 返回布局：[load_ms, ctx_size, pp_tokens, gen_tokens, ttft_ms, pp_tps, tg_tps,
//            n_chunks, n_samples, chunk_tps..., rss_mb...]
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_devicefit_app_LlamaBenchmark_nativeLongRun(
        JNIEnv * env, jobject /* thiz */, jstring j_path, jint j_threads,
        jint j_ctx_size, jint j_pp_tokens, jint j_gen_tokens) {
    const char * path_chars = env->GetStringUTFChars(j_path, nullptr);
    if (path_chars == nullptr) {
        throw_io(env, "无法读取模型路径");
        return nullptr;
    }
    const std::string path(path_chars);
    env->ReleaseStringUTFChars(j_path, path_chars);

    const int threads = std::max(1, static_cast<int>(j_threads));
    const int ctx_size = std::max(512, static_cast<int>(j_ctx_size));
    const int pp_tokens = std::max(8, std::min(static_cast<int>(j_pp_tokens), ctx_size / 2));
    const int gen_tokens = std::max(16, std::min(static_cast<int>(j_gen_tokens), ctx_size - pp_tokens));

    llama_backend_init();

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;

    const double load_start = now_ms();
    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    const double load_ms = now_ms() - load_start;
    if (model == nullptr) {
        LOGE("long-run: model load failed: %s", path.c_str());
        llama_backend_free();
        throw_io(env, "llama.cpp 加载模型失败（文件损坏或内存不足）");
        return nullptr;
    }

    const llama_vocab * vocab = llama_model_get_vocab(model);
    std::vector<llama_token> base(1024);
    int32_t n_base = llama_tokenize(
            vocab, kPromptText, static_cast<int32_t>(std::strlen(kPromptText)),
            base.data(), static_cast<int32_t>(base.size()), true, false);
    if (n_base < 0) {
        base.resize(static_cast<size_t>(-n_base));
        n_base = llama_tokenize(
                vocab, kPromptText, static_cast<int32_t>(std::strlen(kPromptText)),
                base.data(), static_cast<int32_t>(base.size()), true, false);
    }
    if (n_base <= 0) {
        llama_model_free(model);
        llama_backend_free();
        throw_io(env, "分词失败");
        return nullptr;
    }
    base.resize(static_cast<size_t>(n_base));

    std::vector<llama_token> prompt;
    prompt.reserve(static_cast<size_t>(pp_tokens));
    while (static_cast<int>(prompt.size()) < pp_tokens) {
        const size_t take = std::min(
                base.size(), static_cast<size_t>(pp_tokens) - prompt.size());
        prompt.insert(prompt.end(), base.begin(), base.begin() + take);
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(ctx_size);
    cparams.n_batch = std::max(32, pp_tokens);
    cparams.n_ubatch = cparams.n_batch;
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;
    cparams.no_perf = true;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (ctx == nullptr) {
        llama_model_free(model);
        llama_backend_free();
        throw_io(env, "无法创建长上下文推理上下文");
        return nullptr;
    }

    std::vector<double> rss_samples;
    rss_samples.reserve(5);
    rss_samples.push_back(read_rss_mb());

    const double prefill_start = now_ms();
    llama_batch batch = llama_batch_get_one(
            prompt.data(), static_cast<int32_t>(prompt.size()));
    const int32_t rc = llama_decode(ctx, batch);
    const double ttft_ms = now_ms() - prefill_start;
    if (rc != 0) {
        llama_free(ctx);
        llama_model_free(model);
        llama_backend_free();
        throw_io(env, "prompt 处理失败（上下文过长或内存不足）");
        return nullptr;
    }

    llama_sampler * sampler = llama_sampler_chain_init(
            llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    llama_token token = llama_sampler_sample(sampler, ctx, -1);

    const int chunk_count = 4;
    std::vector<int> chunk_bounds;
    for (int c = 1; c <= chunk_count; ++c) {
        const int bound = gen_tokens * c / chunk_count;
        if (bound > 0 && (chunk_bounds.empty() || bound > chunk_bounds.back())) {
            chunk_bounds.push_back(bound);
        }
    }
    std::vector<double> chunk_tps;
    chunk_tps.reserve(chunk_bounds.size());

    const double gen_start = now_ms();
    double chunk_start = gen_start;
    int generated = 0;
    int prev_bound = 0;
    size_t next_chunk = 0;
    bool failed = false;
    for (int i = 0; i < gen_tokens; ++i) {
        llama_batch one = llama_batch_get_one(&token, 1);
        if (llama_decode(ctx, one) != 0) {
            failed = true;
            break;
        }
        ++generated;
        token = llama_sampler_sample(sampler, ctx, -1);

        if (next_chunk < chunk_bounds.size() && generated >= chunk_bounds[next_chunk]) {
            const double now = now_ms();
            const double elapsed = (now - chunk_start) / 1000.0;
            const int chunk_tokens = chunk_bounds[next_chunk] - prev_bound;
            chunk_tps.push_back(
                    elapsed > 0.0 ? static_cast<double>(chunk_tokens) / elapsed : 0.0);
            prev_bound = chunk_bounds[next_chunk];
            chunk_start = now;
            ++next_chunk;
            rss_samples.push_back(read_rss_mb());
        }
    }
    const double gen_ms = now_ms() - gen_start;

    llama_sampler_free(sampler);
    llama_free(ctx);
    llama_model_free(model);
    llama_backend_free();

    if (failed && generated == 0) {
        throw_io(env, "生成阶段失败（内存不足）");
        return nullptr;
    }

    const double pp_seconds = ttft_ms / 1000.0;
    const double gen_seconds = gen_ms / 1000.0;
    const double pp_tps = pp_seconds > 0.0 ? pp_tokens / pp_seconds : 0.0;
    const double tg_tps = gen_seconds > 0.0 ? generated / gen_seconds : 0.0;

    const jsize n_chunks = static_cast<jsize>(chunk_tps.size());
    const jsize n_samples = static_cast<jsize>(rss_samples.size());
    const jsize out_len = 9 + n_chunks + n_samples;
    jdoubleArray out = env->NewDoubleArray(out_len);
    if (out == nullptr) {
        return nullptr;
    }

    std::vector<double> result;
    result.reserve(static_cast<size_t>(out_len));
    result.push_back(load_ms);
    result.push_back(static_cast<double>(ctx_size));
    result.push_back(static_cast<double>(pp_tokens));
    result.push_back(static_cast<double>(generated));
    result.push_back(ttft_ms);
    result.push_back(pp_tps);
    result.push_back(tg_tps);
    result.push_back(static_cast<double>(n_chunks));
    result.push_back(static_cast<double>(n_samples));
    for (double v : chunk_tps) result.push_back(v);
    for (double v : rss_samples) result.push_back(v);

    LOGI("long-run: gen=%d ctx=%d pp=%.2f t/s tg=%.2f t/s chunks=%d rss=%.0f->%.0f MB",
         generated, ctx_size, pp_tps, tg_tps, static_cast<int>(n_chunks),
         rss_samples.front(), rss_samples.back());

    env->SetDoubleArrayRegion(out, 0, out_len, result.data());
    return out;
}
