package dev.recursivecraft.client;

import com.sun.jna.*;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFWNativeWin32;

/** Read Windows composition state without touching the IME candidate window or committed characters. */
final class SearchImeGuard {
    private interface Imm32 extends com.sun.jna.win32.StdCallLibrary {
        Pointer ImmGetContext(Pointer hwnd);
        int ImmGetCompositionStringW(Pointer context,int index,Pointer buffer,int length);
        boolean ImmReleaseContext(Pointer hwnd,Pointer context);
    }
    private static Imm32 imm;
    static boolean composing(){
        if(!Platform.isWindows())return false;
        try {
            return composingOnWindow(GLFWNativeWin32.glfwGetWin32Window(Minecraft.getInstance().getWindow().getWindow()));
        }catch(LinkageError|RuntimeException e){return true;} // Fail closed: leave candidate keys with the host.
    }
    static boolean composingOnWindow(long nativeWindow){
        if(!Platform.isWindows())return false;
        try {
            if(imm==null)imm=Native.load("imm32",Imm32.class);
            Pointer hwnd=new Pointer(nativeWindow);
            Pointer context=imm.ImmGetContext(hwnd);if(context==null)return false;
            try{return imm.ImmGetCompositionStringW(context,8,Pointer.NULL,0)>0;}
            finally{imm.ImmReleaseContext(hwnd,context);}
        }catch(LinkageError|RuntimeException e){return true;}
    }
}
