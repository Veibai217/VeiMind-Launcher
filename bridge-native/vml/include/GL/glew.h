/*
 * Minimal GLEW compatibility header mapping Arc SDLGL JNI calls directly onto
 * Android's native OpenGL ES 3.x implementation (libGLESv3.so / libGLESv2.so).
 *
 * Only 15 EXT framebuffer/renderbuffer aliases and glewInit()/glewGetErrorString()
 * were missing from GLES3 headers; every other GL symbol and GL_* enum used by
 * SDLGL.cpp exists natively in GLES3.
 */
#ifndef VML_GLES3_GLEW_SHIM_H
#define VML_GLES3_GLEW_SHIM_H

#include <GLES3/gl3.h>
#include <GLES3/gl31.h>
#include <GLES3/gl32.h>
#include <GLES2/gl2ext.h>

#ifdef __cplusplus
extern "C" {
#endif

#define GLEW_OK 0
typedef unsigned int GLEnum;

static inline GLenum glewInit(void) { return (GLenum)GLEW_OK; }
static inline const unsigned char *glewGetErrorString(GLenum error) {
    (void)error;
    return (const unsigned char *)"No GLEW error (native GLES3 bridge)";
}

/* Desktop FBO extension aliases -> GLES3 core equivalents */
#define glGenFramebuffersEXT                    glGenFramebuffers
#define glBindFramebufferEXT                    glBindFramebuffer
#define glDeleteFramebuffersEXT                 glDeleteFramebuffers
#define glCheckFramebufferStatusEXT             glCheckFramebufferStatus
#define glFramebufferTexture2DEXT               glFramebufferTexture2D
#define glGetFramebufferAttachmentParameterivEXT glGetFramebufferAttachmentParameteriv
#define glIsFramebufferEXT                      glIsFramebuffer
#define glGenerateMipmapEXT                     glGenerateMipmap
#define glGenRenderbuffersEXT                   glGenRenderbuffers
#define glBindRenderbufferEXT                   glBindRenderbuffer
#define glRenderbufferStorageEXT                glRenderbufferStorage
#define glDeleteRenderbuffersEXT                glDeleteRenderbuffers
#define glFramebufferRenderbufferEXT            glFramebufferRenderbuffer
#define glGetRenderbufferParameterivEXT         glGetRenderbufferParameteriv
#define glIsRenderbufferEXT                     glIsRenderbuffer

#ifndef GL_FRAMEBUFFER
#define GL_FRAMEBUFFER GL_FRAMEBUFFER_EXT
#endif
#ifndef GL_RENDERBUFFER
#define GL_RENDERBUFFER GL_RENDERBUFFER_EXT
#endif

#ifdef __cplusplus
}
#endif

#endif /* VML_GLES3_GLEW_SHIM_H */
