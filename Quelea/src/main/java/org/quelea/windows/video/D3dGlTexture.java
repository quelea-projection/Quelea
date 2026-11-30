package org.quelea.windows.video;

import com.sun.jna.Function;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.EXTMemoryObject.*;
import static org.lwjgl.opengl.EXTMemoryObjectWin32.*;
import static org.lwjgl.opengl.WGLNVDXInterop.*;

/** Imports a Direct3D converter texture into the current WGL context. */
final class D3dGlTexture {
    /** Query the current WGL adapter before choosing a decoder on a hybrid system. */
    static long adapterLuid() {
        long address = GL.getFunctionProvider().getFunctionAddress("glGetUnsignedBytevEXT");
        if (address == 0) return 0;
        try (Memory luid = new Memory(8)) {
            luid.clear();
            Function.getFunction(new Pointer(address)).invokeVoid(new Object[]{GL_DEVICE_LUID_EXT, luid});
            return luid.getLong(0);
        }
    }

    interface D3d12 extends Library {
        D3d12 API = GpuVideoOutput.load("gstd3d12", D3d12.class);
        boolean gst_is_d3d12_memory(Pointer memory);
        boolean gst_d3d12_memory_sync(Pointer memory);
        boolean gst_d3d12_memory_get_nt_handle(Pointer memory, PointerByReference handle);
        boolean gst_d3d12_memory_get_plane_rectangle(Pointer memory, int plane, int[] rectangle);
    }

    static int importD3d12(Pointer memory) {
        PointerByReference handle = new PointerByReference();
        int[] rect = new int[4];
        if (!GL.getCapabilities().GL_EXT_memory_object_win32 || !D3d12.API.gst_is_d3d12_memory(memory)
                || !D3d12.API.gst_d3d12_memory_get_plane_rectangle(memory, 0, rect)
                || !D3d12.API.gst_d3d12_memory_get_nt_handle(memory, handle)
                || !D3d12.API.gst_d3d12_memory_sync(memory)) {
            throw new IllegalStateException("Cannot share the Direct3D 12 texture");
        }
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        int storage = glCreateMemoryObjectsEXT();
        try {
            glMemoryObjectParameteriEXT(storage, GL_DEDICATED_MEMORY_OBJECT_EXT, GL_TRUE);
            // NT handles remain owned by GstMemory. A committed D3D resource
            // has an implicit size and the GL import requires a zero offset.
            glImportMemoryWin32HandleEXT(storage, 0, GL_HANDLE_TYPE_D3D12_RESOURCE_EXT,
                    Pointer.nativeValue(handle.getValue()));
            int texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            glTexStorageMem2DEXT(GL_TEXTURE_2D, 1, GL_RGBA8, rect[2], rect[3], storage, 0);
            return texture;
        } finally {
            glBindTexture(GL_TEXTURE_2D, previous);
            glDeleteMemoryObjectsEXT(storage);
        }
    }

    interface D3d extends Library {
        D3d API = GpuVideoOutput.load("gstd3d11", D3d.class);
        boolean gst_is_d3d11_memory(Pointer memory);
        Pointer gst_d3d11_memory_get_resource_handle(Pointer memory);
        boolean gst_d3d11_memory_get_texture_desc(Pointer memory, int[] desc);
    }

    private long device;
    private long dxDevice;
    private long object;
    private boolean locked;
    private int texture;

    int lock(Pointer memory) {
        if (!GL.getCapabilitiesWGL().WGL_NV_DX_interop2 || !D3d.API.gst_is_d3d11_memory(memory)) {
            throw new IllegalStateException("Direct3D 11 texture sharing unavailable");
        }
        // D3D11_TEXTURE2D_DESC must describe one ordinary RGBA8 texture.
        int[] desc = new int[11];
        if (!D3d.API.gst_d3d11_memory_get_texture_desc(memory, desc) || desc[2] != 1 || desc[3] != 1
                || desc[4] != 28 || desc[5] != 1 || desc[7] != 0) {
            throw new IllegalStateException("Unsupported Direct3D texture layout");
        }
        Pointer resource = D3d.API.gst_d3d11_memory_get_resource_handle(memory);
        if (resource == null) throw new IllegalStateException("Missing Direct3D texture");
        PointerByReference owner = new PointerByReference();
        // ID3D11DeviceChild::GetDevice returns an owned COM reference.
        method(resource, 3).invokeVoid(new Object[]{resource, owner});
        Pointer ptr = owner.getValue();
        try {
            if (device != Pointer.nativeValue(ptr)) {
                close();
                dxDevice = wglDXOpenDeviceNV(Pointer.nativeValue(ptr));
                if (dxDevice == 0) throw new IllegalStateException("Decoder and WGL devices cannot share textures");
                device = Pointer.nativeValue(ptr);
            }
        } finally {
            method(ptr, 2).invokeInt(new Object[]{ptr}); // IUnknown::Release
        }
        texture = glGenTextures();
        object = wglDXRegisterObjectNV(dxDevice, Pointer.nativeValue(resource), texture, GL_TEXTURE_2D,
                WGL_ACCESS_READ_ONLY_NV);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            locked = object != 0 && wglDXLockObjectsNV(dxDevice, stack.pointers(object));
        }
        if (!locked) throw new IllegalStateException("Cannot acquire shared Direct3D texture");
        return texture;
    }

    private static Function method(Pointer instance, int index) {
        return Function.getFunction(instance.getPointer(0).getPointer((long) index * Long.BYTES));
    }

    void unlock() {
        if (locked) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                wglDXUnlockObjectsNV(dxDevice, stack.pointers(object));
            }
            locked = false;
        }
        if (object != 0) wglDXUnregisterObjectNV(dxDevice, object);
        if (texture != 0) glDeleteTextures(texture);
        texture = 0;
        object = 0;
    }

    void close() {
        unlock();
        if (dxDevice != 0) wglDXCloseDeviceNV(dxDevice);
        dxDevice = 0;
        device = 0;
    }
}
