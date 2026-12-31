/*
 * Copyright (c) Anuken and Arc contributors (Apache License 2.0).
 * Android embedded-JVM adaptation for VeiMind Launcher.
 *
 * Loaded from veimind-bridge.jar placed ahead of Mindustry.jar on the JVM classpath,
 * shadowing the desktop X11 configuration of arc.backend.sdl.SdlApplication.
 */
package arc.backend.sdl;

import arc.*;
import arc.audio.*;
import arc.backend.sdl.jni.*;
import arc.files.*;
import arc.func.*;
import arc.graphics.*;
import arc.math.geom.*;
import arc.scene.ui.*;
import arc.struct.*;
import arc.util.*;
import io.github.veibai.vml.bridge.BridgeJvm;

import java.net.*;
import java.util.*;

import static arc.backend.sdl.jni.SDL.*;

public class SdlApplication implements Application{
    private final Seq<ApplicationListener> listeners = new Seq<>();
    private final TaskQueue runnables = new TaskQueue();
    private final int[] inputs = new int[64];

    final SdlGraphics graphics;
    final SdlInput input;
    final SdlConfig config;
    final Thread mainThread;

    boolean running = true;
    long window, context;

    /** SDL_GL_CONTEXT_PROFILE_ES = 0x0004 (OpenGL ES profile required by Android EGL). */
    private static final int SDL_GL_CONTEXT_PROFILE_ES = 4;

    public SdlApplication(ApplicationListener listener, SdlConfig config){
        this.config = config;
        SeqCompat.add(this.listeners, listener);

        mainThread = Thread.currentThread();

        init();

        Core.app = this;
        Core.files = new SdlFiles();
        Core.graphics = this.graphics = new SdlGraphics(this);
        Core.input = this.input = new SdlInput();
        Core.settings = new Settings();
        Core.audio = new Audio(!config.disableAudio && !Boolean.getBoolean("veimind.disableAudio"));

        graphics.updateSize(config.width, config.height);
        addTextInputListener();

        try{
            loop();
            listen(ApplicationListener::exit);
        }finally{
            try{
                cleanup();
            }catch(Throwable error){
                error.printStackTrace();
            }
        }
    }

    /** Used for Scene text fields. */
    private void addTextInputListener(){
        addListener(new ApplicationListener(){
            TextField lastFocus;

            @Override
            public void update(){
                if(Core.scene != null && Core.scene.getKeyboardFocus() instanceof TextField){
                    TextField next = (TextField)Core.scene.getKeyboardFocus();
                    if(lastFocus == null){
                        SDL_StartTextInput();
                    }
                    lastFocus = next;
                }else if(lastFocus != null){
                    SDL_StopTextInput();
                    lastFocus = null;
                }

                if(lastFocus != null){
                    Vec2 pos = lastFocus.localToStageCoordinates(Tmp.v1.setZero());
                    SDL_SetTextInputRect((int)pos.x, Core.graphics.getHeight() - 1 - (int)(pos.y + lastFocus.getHeight()), (int)lastFocus.getWidth(), (int)lastFocus.getHeight());
                }
            }
        });
    }

    private void init(){
        // "arc", "arc-freetype" and "sdl-arc" were preloaded from Android bionic .so files
        // by GameBootstrap and registered via SharedLibraryLoader.setLoaded().
        ArcNativesLoader.load();
        // arc.util.NativeUtils only exists in newer Arc (e.g. v160.9). Older Arc bundled in v135/v146
        // does not ship this class; UTF-8 is already enforced via -Dfile.encoding/-Dsun.jnu.encoding.
        try{
            Class<?> nu = Class.forName("arc.util.NativeUtils", false, SdlApplication.class.getClassLoader());
            nu.getMethod("forceUtf8Locale").invoke(null);
        }catch(Throwable ignored){
            // Intentionally ignored on older Arc versions.
        }

        // Force our pure-C "vml" video driver (first in bootstrap[], explicit hint for safety).
        SDL_SetHint("SDL_VIDEODRIVER", "vml");
        SDL_SetHint("SDL_VIDEO_DRIVER", "vml");
        SDL_SetHint("SDL_ANDROID_BLOCK_ON_PAUSE", "0");
        SDL_SetHint("SDL_TOUCH_MOUSE_EVENTS", "0");
        SDL_SetHint("SDL_IME_SHOW_UI", "0");

        io.github.veibai.vml.bridge.BridgeJvm.nativePrepareSdl();
        check(SDL_Init(SDL_INIT_VIDEO | SDL_INIT_EVENTS));

        SDL_SetHint("SDL_IME_SHOW_UI", "0");

        // EGL OpenGL ES profile (never desktop CORE/COMPATIBILITY profiles on Android).
        check(SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES));

        check(SDL_GL_SetAttribute(SDL_GL_RED_SIZE, config.r));
        check(SDL_GL_SetAttribute(SDL_GL_GREEN_SIZE, config.g));
        check(SDL_GL_SetAttribute(SDL_GL_BLUE_SIZE, config.b));
        check(SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, config.depth));
        check(SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, config.stencil));
        check(SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1));

        int flags = SDL_WINDOW_OPENGL | SDL_WINDOW_SHOWN;

        window = SDL_CreateWindow(config.title, config.width, config.height, flags);
        if(window == 0) throw new SdlError();

        SdlError finalError = null;
        boolean createdContext = false;

        for(int[] attemptedVersion : config.glVersions){
            check(SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES));
            check(SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, attemptedVersion[0]));
            check(SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, attemptedVersion[1]));

            try{
                context = SDL_GL_CreateContext(window);
                if(context == 0) throw new SdlError();

                createdContext = true;
                break;
            }catch(SdlError error){
                finalError = error;
                Log.err("Failed to initialize OpenGL ES @.@: @", attemptedVersion[0], attemptedVersion[1], Strings.getSimpleMessage(error));
            }
        }

        if(finalError != null && !createdContext) throw finalError;

        if(config.vSyncEnabled){
            SDL_GL_SetSwapInterval(1);
        }

        int[] ver = new int[3];
        SDL_GetVersion(ver);
        Log.info("[Core] Initialized SDL v@.@.@", ver[0], ver[1], ver[2]);
        BridgeJvm.sendStatus("OpenGL ES context ready");
    }

    private void loop(){
        graphics.updateSize(config.width, config.height);
        listen(ApplicationListener::init);

        while(running){
            while(SDL_PollEvent(inputs)){
                if(inputs[0] == SDL_EVENT_QUIT){
                    running = false;
                }else if(inputs[0] == SDL_EVENT_WINDOW){
                    int type = inputs[1];
                    if(type == SDL_WINDOWEVENT_SIZE_CHANGED){
                        graphics.updateSize(inputs[2], inputs[3]);
                        listen(l -> l.resize(inputs[2], inputs[3]));
                    }else if(type == SDL_WINDOWEVENT_FOCUS_GAINED){
                        listen(ApplicationListener::resume);
                    }else if(type == SDL_WINDOWEVENT_FOCUS_LOST){
                        listen(ApplicationListener::pause);
                    }
                }else if(inputs[0] == SDL_EVENT_MOUSE_MOTION ||
                    inputs[0] == SDL_EVENT_MOUSE_BUTTON ||
                    inputs[0] == SDL_EVENT_MOUSE_WHEEL ||
                    inputs[0] == SDL_EVENT_KEYBOARD ||
                    inputs[0] == SDL_EVENT_TEXT_INPUT ||
                    inputs[0] == SDL_EVENT_TEXT_EDIT){
                    input.handleInput(inputs);
                }
            }

            graphics.update();
            input.update();
            defaultUpdate();

            listen(ApplicationListener::update);

            runnables.run();

            SDL_GL_SwapWindow(window);
            input.postUpdate();
        }
    }

    private void listen(Cons<ApplicationListener> cons){
        synchronized(listeners){
            for(ApplicationListener l : listeners){
                cons.get(l);
            }
        }
    }

    private void cleanup(){
        listen(l -> {
            l.pause();
            try{
                l.dispose();
            }catch(Throwable t){
                t.printStackTrace();
            }
        });
        dispose();

        SDL_DestroyWindow(window);
        SDL_Quit();
    }

    private void check(int code){
        if(code != 0){
            throw new SdlError();
        }
    }

    public long getWindow(){
        return window;
    }

    @Override
    public Thread getMainThread(){
        return mainThread;
    }

    @Override
    public boolean openFolder(String file){
        BridgeJvm.sendOpenFolder(file);
        return true;
    }

    @Override
    public boolean openURI(String url){
        if(url == null || url.isEmpty() || url.startsWith("-")) return false;
        try{
            URI.create(url);
        }catch(Exception wrong){
            return false;
        }
        BridgeJvm.sendOpenUrl(url);
        return true;
    }

    @Override
    public Seq<ApplicationListener> getListeners(){
        return listeners;
    }

    /*
     * Platform flags chosen deliberately for HotSpot-on-Android:
     * - getType() = android -> SdlGraphics/GLVersion treats context as GLES.
     * - isDesktop() = false -> Arc Shader preprocessor emits "#version 300 es" GLSL ES 3.00.
     * - isMobile()  = true  -> Shader preprocessor emits explicit "out lowp vec4 fragColor"
     *                         BEFORE precision declarations (required by GLSL ES 3.00 spec).
     * - isAndroid() = false -> Mindustry Vars.android = false -> Java .class mods load via
     *                         URLClassLoader on HotSpot instead of requiring classes.dex.
     */
    @Override
    public ApplicationType getType(){
        return ApplicationType.android;
    }

    @Override
    public boolean isDesktop(){
        return false;
    }

    @Override
    public boolean isAndroid(){
        return false;
    }

    @Override
    public boolean isMobile(){
        return true;
    }

    @Override
    public String getClipboardText(){
        return SDL_GetClipboardText();
    }

    @Override
    public void setClipboardText(String text){
        SDL_SetClipboardText(text);
    }

    @Override
    public void post(Runnable runnable){
        runnables.post(runnable);
    }

    @Override
    public void exit(){
        running = false;
    }

    public static class SdlError extends RuntimeException{
        public SdlError(){
            super(SDL_GetError());
        }
    }
}
