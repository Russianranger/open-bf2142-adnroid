// OpenBF2142 for Android: the launcher's game data import (libbf2142import.so). The player picks the folder
// of their own Battlefield 2142 installer; the Java side opens its files (data1.hdr, data1.cab, data2.cab,
// BF2142_Update_1.50.exe, BF2142_Patch_1.51.exe) and passes /proc/self/fd paths, and tools/isextract unpacks
// and patches them into the game folder. Nothing from the installer is run.
#include <jni.h>

#include <stdio.h>
#include <string>
#include <vector>

#include "isextract.h"
#include "rtpatch.h"

namespace {

struct Callback {
    JNIEnv* env;
    jobject listener;
    jmethodID onLine;
    jmethodID onProgress;
};

void logLine(void* user, const char* line)
{
    Callback* cb = static_cast<Callback*>(user);
    jstring s = cb->env->NewStringUTF(line);
    cb->env->CallVoidMethod(cb->listener, cb->onLine, s);
    cb->env->DeleteLocalRef(s);
}

void progress(void* user, const char* part, int done, int total, const char* file)
{
    Callback* cb = static_cast<Callback*>(user);
    jstring p = cb->env->NewStringUTF(part);
    jstring f = cb->env->NewStringUTF(file ? file : "");
    cb->env->CallVoidMethod(cb->listener, cb->onProgress, p, done, total, f);
    cb->env->DeleteLocalRef(p);
    cb->env->DeleteLocalRef(f);
}

} // namespace

extern "C" JNIEXPORT jint JNICALL Java_io_github_sami16kazah_openbf2142_GameImport_nativeImport(JNIEnv* env, jclass,
    jobjectArray names, jobjectArray paths, jstring out, jboolean movies, jobject listener)
{
    const jsize n = env->GetArrayLength(names);
    std::vector<std::string> nameStore, pathStore;
    for (jsize i = 0; i < n; ++i) {
        auto get = [env](jobjectArray array, jsize index) {
            jstring s = static_cast<jstring>(env->GetObjectArrayElement(array, index));
            const char* c = env->GetStringUTFChars(s, nullptr);
            std::string value = c ? c : "";
            env->ReleaseStringUTFChars(s, c);
            env->DeleteLocalRef(s);
            return value;
        };
        nameStore.push_back(get(names, i));
        pathStore.push_back(get(paths, i));
    }
    std::vector<const char*> nameList, pathList;
    for (jsize i = 0; i < n; ++i) {
        nameList.push_back(nameStore[i].c_str());
        pathList.push_back(pathStore[i].c_str());
    }
    jclass cls = env->GetObjectClass(listener);
    Callback cb {env, listener, env->GetMethodID(cls, "onLine", "(Ljava/lang/String;)V"),
        env->GetMethodID(cls, "onProgress", "(Ljava/lang/String;IILjava/lang/String;)V")};
    isx_set_log(logLine, &cb);
    rtp_set_log(logLine, &cb);
    IsxOptions opt {};
    opt.movies = movies ? 1 : 0;
    opt.progress = progress;
    opt.progressUser = &cb;
    const char* outDir = env->GetStringUTFChars(out, nullptr);
    const int result = isx_import_files(nameList.data(), pathList.data(), static_cast<int>(n), outDir, &opt);
    env->ReleaseStringUTFChars(out, outDir);
    isx_set_log(nullptr, nullptr);
    rtp_set_log(nullptr, nullptr);
    return result;
}
