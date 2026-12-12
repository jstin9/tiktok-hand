package com.jstn9.tiktokmod.browser;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

import java.util.Arrays;
import java.util.stream.Collectors;

/** Adapts the launcher JVM's stdin/stdout pipes to Chrome's Windows handle switch. */
public final class WindowsChromePipe {
    public interface StandardHandles extends StdCallLibrary {
        HANDLE GetStdHandle(int id);
    }

    private WindowsChromePipe() {}

    public static void main(String[] args) {
        var handles = Native.load("kernel32", StandardHandles.class);
        var kernel = Kernel32.INSTANCE;
        HANDLE input = handles.GetStdHandle(-10);
        HANDLE output = handles.GetStdHandle(-11);
        HANDLE diagnostics = handles.GetStdHandle(-12);
        for (HANDLE handle : new HANDLE[]{input, output, diagnostics}) {
            if (handle == null || WinBase.INVALID_HANDLE_VALUE.equals(handle)
                    || !kernel.SetHandleInformation(handle, 1, 1)) {
                throw new IllegalStateException("Could not pass Chrome pipe handles");
            }
        }

        // Open NUL for Chrome's standard input so nothing can read from the CDP read pipe accidentally.
        var inheritable = new WinBase.SECURITY_ATTRIBUTES();
        inheritable.bInheritHandle = true;
        HANDLE nulInput = kernel.CreateFile("NUL", WinNT.GENERIC_READ,
                WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE, inheritable, WinNT.OPEN_EXISTING, 0, null);
        boolean closeNul = nulInput != null && !WinBase.INVALID_HANDLE_VALUE.equals(nulInput);

        // Chrome inherits pipe handles on Windows. Keep ordinary output separate from protocol messages.
        var startup = new WinBase.STARTUPINFO();
        startup.dwFlags = WinBase.STARTF_USESTDHANDLES;
        startup.hStdInput = closeNul ? nulInput : input;
        startup.hStdOutput = diagnostics;
        startup.hStdError = diagnostics;
        boolean headless = Arrays.stream(args).anyMatch(arg -> arg.startsWith("--headless"));
        var process = new WinBase.PROCESS_INFORMATION();
        String command = Arrays.stream(args).map(WindowsChromePipe::quote).collect(Collectors.joining(" "))
                + " --remote-debugging-io-pipes=" + handleValue(input) + "," + handleValue(output);
        boolean created;
        try {
            created = kernel.CreateProcessW(args[0], (command + "\0").toCharArray(), null, null, true,
                    new DWORD(headless ? WinBase.CREATE_NO_WINDOW : 0), null, null, startup, process);
        } finally {
            if (closeNul) kernel.CloseHandle(nulInput);
        }
        if (!created) throw new IllegalStateException("Could not launch Chrome: " + kernel.GetLastError());

        kernel.CloseHandle(process.hThread);
        int exitCode;
        try {
            if (kernel.WaitForSingleObject(process.hProcess, WinBase.INFINITE) != WinBase.WAIT_OBJECT_0)
                throw new IllegalStateException("Could not wait for Chrome");
            var result = new IntByReference();
            if (!kernel.GetExitCodeProcess(process.hProcess, result)) throw new IllegalStateException("Chrome exit status unavailable");
            exitCode = result.getValue();
        } finally {
            kernel.CloseHandle(process.hProcess);
        }
        System.exit(exitCode);
    }

    private static String handleValue(HANDLE handle) {
        return Long.toUnsignedString(Pointer.nativeValue(handle.getPointer()));
    }

    static String quote(String value) {
        var result = new StringBuilder("\"");
        int slashes = 0;
        for (char c : value.toCharArray()) {
            if (c == '\\') {
                slashes++;
                continue;
            }
            result.append("\\".repeat(c == '"' ? slashes * 2 + 1 : slashes)).append(c);
            slashes = 0;
        }
        return result.append("\\".repeat(slashes * 2)).append('"').toString();
    }
}
