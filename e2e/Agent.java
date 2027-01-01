import java.awt.Window;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import javax.swing.JFrame;

/** Waits for the window of Gephi and starts the driver where it sees the classes of Gephi. */
public class Agent {

    public static void premain(String argument) {
        String[] args = argument.split(",");
        Thread thread = new Thread(() -> start(args), "Driver");
        thread.setDaemon(true);
        thread.start();
    }

    private static void start(String[] args) {
        try {
            ClassLoader modules = null;
            while (modules == null) {
                Thread.sleep(500);
                for (Window window : Window.getWindows()) {
                    if (window instanceof JFrame frame && frame.isShowing() && frame.getJMenuBar() != null) {
                        modules = systemLoader();
                    }
                }
            }
            URLClassLoader loader = new URLClassLoader(new URL[] {new File(args[0]).toURI().toURL()}, modules);
            loader.loadClass("Drive").getMethod("drive", String[].class).invoke(null, (Object) args);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    private static ClassLoader systemLoader() throws Exception {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            ClassLoader loader = thread.getContextClassLoader();
            if (loader != null && loader.getClass().getName().contains("SystemClassLoader")) {
                return loader;
            }
        }
        return null;
    }
}
