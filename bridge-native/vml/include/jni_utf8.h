/* Proper UTF-8 <-> Java UTF-16 conversion (handles supplementary characters/emoji safely). */
#ifndef VML_JNI_UTF8_H
#define VML_JNI_UTF8_H

#include <jni.h>
#include <string>
#include <vector>
#include <stdint.h>

static inline std::string jstringToUtf8(JNIEnv *env, jstring str) {
    if (!str) return std::string();
    jsize len = env->GetStringLength(str);
    const jchar *chars = env->GetStringChars(str, nullptr);
    std::string out;
    if (chars) {
        out.reserve((size_t)len * 2);
        for (jsize i = 0; i < len; ++i) {
            uint32_t cp = chars[i];
            if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
                uint32_t low = chars[i + 1];
                if (low >= 0xDC00 && low <= 0xDFFF) {
                    cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                    ++i;
                }
            }
            if (cp < 0x80) {
                out.push_back((char)cp);
            } else if (cp < 0x800) {
                out.push_back((char)(0xC0 | (cp >> 6)));
                out.push_back((char)(0x80 | (cp & 0x3F)));
            } else if (cp < 0x10000) {
                out.push_back((char)(0xE0 | (cp >> 12)));
                out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
                out.push_back((char)(0x80 | (cp & 0x3F)));
            } else {
                out.push_back((char)(0xF0 | (cp >> 18)));
                out.push_back((char)(0x80 | ((cp >> 12) & 0x3F)));
                out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
                out.push_back((char)(0x80 | (cp & 0x3F)));
            }
        }
        env->ReleaseStringChars(str, chars);
    }
    return out;
}

static inline jstring utf8ToJstring(JNIEnv *env, const char *bytes, size_t n) {
    if (!bytes || n == 0) return env->NewStringUTF("");
    std::vector<jchar> out;
    out.reserve(n);
    size_t i = 0;
    while (i < n) {
        uint32_t c = (unsigned char)bytes[i];
        uint32_t cp = 0;
        size_t adv = 1;
        if (c < 0x80) { cp = c; adv = 1; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < n) { cp = ((c & 0x1F) << 6) | ((unsigned char)bytes[i+1] & 0x3F); adv = 2; }
        else if ((c & 0xF0) == 0xE0 && i + 2 < n) { cp = ((c & 0x0F) << 12) | (((unsigned char)bytes[i+1] & 0x3F) << 6) | ((unsigned char)bytes[i+2] & 0x3F); adv = 3; }
        else if ((c & 0xF8) == 0xF0 && i + 3 < n) { cp = ((c & 0x07) << 18) | (((unsigned char)bytes[i+1] & 0x3F) << 12) | (((unsigned char)bytes[i+2] & 0x3F) << 6) | ((unsigned char)bytes[i+3] & 0x3F); adv = 4; }
        else { cp = 0xFFFD; adv = 1; }
        i += adv;
        if (cp > 0xFFFF) {
            cp -= 0x10000;
            out.push_back((jchar)(0xD800 + (cp >> 10)));
            out.push_back((jchar)(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back((jchar)cp);
        }
    }
    return env->NewString(out.data(), (jsize)out.size());
}

#endif
