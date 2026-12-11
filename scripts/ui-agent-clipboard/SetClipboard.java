/*
 * Sets the device clipboard to everything on standard input, for `scripts/ui-agent paste`.
 *
 * `adb shell input text` cannot enter a control character (a raw 0x01 aborts it), can enter no
 * text outside ASCII, and puts the text through the device shell. The clipboard plus a
 * KEYCODE_PASTE event carries the exact bytes instead, because standard input needs no quoting.
 *
 * The framework's ClipboardManager refuses a write from a shell process: the system context it
 * builds claims the package "android", which uid 2000 does not own ("Package android does not
 * belong to 2000"). The hidden IClipboard binder takes the calling package as an argument, so it
 * accepts the write for "com.android.shell", and app_process runs this class without a package
 * installed on the device.
 */
package dev.pohunek.companion.debug.uiagent;

import android.content.ClipData;
import android.os.IBinder;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public final class SetClipboard {
    /** The caller this process may claim: adb's shell uid owns no other package. */
    private static final String CALLER = "com.android.shell";

    private SetClipboard() {}

    public static void main(String[] args) throws Exception {
        String text = new String(readAll(System.in), StandardCharsets.UTF_8);
        Method setPrimaryClip = null;
        Object clipboard = clipboardService();
        for (Method candidate : clipboard.getClass().getDeclaredMethods()) {
            // This build has the five-argument form; the shorter ones android.jar still declares
            // are not on the service, and calling one fails with NoSuchMethodException.
            if ("setPrimaryClip".equals(candidate.getName()) && candidate.getParameterCount() == 5) {
                setPrimaryClip = candidate;
            }
        }
        if (setPrimaryClip == null) {
            throw new IllegalStateException("the clipboard service has no five-argument setPrimaryClip");
        }
        try {
            setPrimaryClip.invoke(clipboard, ClipData.newPlainText("", text), CALLER, null, 0, 0);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw cause instanceof Exception ? (Exception) cause : e;
        }
    }

    /** The clipboard service behind the hidden IClipboard interface. */
    private static Object clipboardService() throws ReflectiveOperationException {
        Class<?> serviceManager = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) serviceManager.getMethod("getService", String.class).invoke(null, "clipboard");
        if (binder == null) throw new IllegalStateException("the device has no clipboard service");
        Class<?> stub = Class.forName("android.content.IClipboard$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (in) {
            return in.readAllBytes();
        }
    }
}
