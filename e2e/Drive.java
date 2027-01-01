import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.MenuSelectionManager;
import javax.swing.text.JTextComponent;
import org.gephi.datalab.api.datatables.DataTablesController;
import org.gephi.graph.api.Graph;
import org.gephi.graph.api.GraphController;
import org.gephi.graph.api.GraphModel;
import org.gephi.graph.api.Node;
import org.gephi.perspective.api.PerspectiveController;
import org.gephi.perspective.spi.Perspective;
import org.gephi.project.api.ProjectController;
import org.gephi.visualization.api.VisualizationController;
import org.gephi.visualization.spi.GraphContextMenuItem;
import org.openide.util.Lookup;

/** Uses the plugin in the real window of Gephi with the mouse. */
public class Drive {

    private static final List<String> NAMES =
            List.of("CERN", "ETH Zurich", "MIT", "Max Planck Society", "Riken", "CNRS");

    private static Robot robot;
    private static File shots;
    private static String proxy;
    private static String plugin;
    private static PrintWriter out;

    /** The arguments: classes, phase, folder for pictures, port of the proxy, file for the result, plugin. */
    public static void drive(String[] args) throws Exception {
        String phase = args[1];
        shots = new File(args[2]);
        proxy = "http://127.0.0.1:" + args[3];
        out = new PrintWriter(new FileWriter(args[4], true), true);
        plugin = args[5];
        try {
            robot = new Robot();
            robot.setAutoDelay(40);
            Thread.sleep(10_000);
            ui(() -> {
                frame().setBounds(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()));
                return null;
            });
            closeDialogs();
            shot("start-" + phase);
            switch (phase) {
                case "install" -> install();
                case "first" -> first();
                default -> second();
            }
            out.println("PASS " + phase);
        } catch (Throwable e) {
            e.printStackTrace(out);
            shot("failed-" + phase);
        }
        Runtime.getRuntime().halt(0);
    }

    /** Tools, Plugins, Downloaded, Add Plugins... */
    private static void install() throws Exception {
        if (isInstalled()) return;
        openFromMenu("Tools", "Plugins");
        JTabbedPane tabs = (JTabbedPane) waitForComponent("the plugin manager", c -> c instanceof JTabbedPane t && t.isShowing() && t.indexOfTab("Downloaded") >= 0);
        ui(() -> { tabs.setSelectedIndex(tabs.indexOfTab("Downloaded")); return null; });
        press("Add Plugins...");
        JFileChooser files = (JFileChooser) waitForComponent("the choice of a file", c -> c instanceof JFileChooser && c.isShowing());
        ui(() -> { files.setSelectedFiles(new File[] {new File(plugin)}); files.approveSelection(); return null; });
        waitFor("the plugin in the list", () -> label("1 plugin selected") != null);
        shot("plugins");
        press("Install");
        press("Next >");
        click(waitForComponent("the license", c -> c instanceof JCheckBox b && b.isShowing() && b.getText().contains("accept")));
        shot("install-1");
        press("Install");
        // The plugin has no signature of a certificate authority.
        press("Continue");
        press("Finish");
        // Gephi starts again by itself, with this driver.
        Thread.sleep(60_000);
        throw new AssertionError("Gephi did not start again");
    }

    private static boolean isInstalled() {
        return Lookup.getDefault().lookupAll(GraphContextMenuItem.class).stream().anyMatch(item -> item.getClass().getName().equals("ai.automatio.gephi.AskNodes"));
    }

    private static void first() throws Exception {
        Graph graph = createGraph();

        // Without a key and without a selection.
        openFromMenu("Window", "Automatio");
        waitFor("the window", () -> button("automatio.ask") != null);
        click(button("automatio.ask"));
        JTextComponent key = (JTextComponent) waitForComponent("the settings", c -> "automatio.apiKey".equals(c.getName()));
        ui(() -> { key.setText("not a key"); return null; });
        waitFor("the refusal of a wrong key", () -> label("This is not an API key") != null);
        shot("settings");
        ui(() -> { key.setText(" aut_test "); return null; });
        press("OK");
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("without a selection there are no names", text("automatio.names") == null);
        check("without a question there is nothing to send", !dialogButton("Ask").isEnabled());
        press("Cancel");

        // The selected rows of the Data Laboratory.
        openFromTable(graph, 0, 1, 2);
        check("the selected names are there", lines(text("automatio.names")).equals(List.of("CERN", "ETH Zurich", "MIT")));
        JComboBox<?> column = (JComboBox<?>) find(c -> "automatio.column".equals(c.getName()));
        check("the label is the first column", column.getItemCount() == 3);
        ui(() -> { column.setSelectedIndex(2); return null; });
        check("another column gives other names", lines(text("automatio.names")).get(0).equals("full CERN"));
        ui(() -> { column.setSelectedIndex(0); return null; });
        JComboBox<?> examples = (JComboBox<?>) find(c -> "automatio.examples".equals(c.getName()));
        ui(() -> { examples.setSelectedIndex(1); return null; });
        check("an example fills the question", text("automatio.question").getText().startsWith("What do these have in common?"));
        shot("question");
        mode("hold");
        press("Ask");
        waitFor("the question to arrive", () -> state().contains("\"url\":\"/api/v1/agent/job-1\""));
        String sent = state();
        check("the key is sent", sent.contains("\"key\":\"Bearer aut_test\""));
        check("the names are sent", sent.contains("\\n\\nCERN\\nETH Zurich\\nMIT\""));
        check("no other node is sent", !sent.contains("Riken"));
        check("the window says so", answer().contains("The agent is working"));
        mode("answer");
        waitFor("the answer", () -> answer().contains("What they share"));
        check("markup in the answer is text", answer().contains("&lt;img"));
        check("no picture is in the answer", !answer().contains("<img"));
        check("no script link is in the answer", !answer().contains("javascript:"));
        check("without a table there is nothing to write", !button("automatio.write").isEnabled());
        shot("answer");
        click(button("automatio.copy"));
        check("Copy gives the Markdown", String.valueOf(Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor)).startsWith("## What they share"));

        // One value per node.
        openFromTable(graph, 0, 1, 2, 3);
        click(find(c -> "automatio.isTable".equals(c.getName())));
        ui(() -> { text("automatio.question").setText("In which year was each one founded?"); return null; });
        waitFor("the demand for a column", () -> label("Write the name of the column to fill.") != null);
        ui(() -> { text("automatio.valueColumn").setText("Founded"); return null; });
        shot("column");
        press("Ask");
        waitFor("the table", () -> answer().contains("Here it is."));
        click(button("automatio.write"));
        waitFor("the word about the columns", () -> label("3 nodes have a value in the columns") != null);
        press("OK");
        Thread.sleep(1500);
        shot("written");
        check("the value is a number at its node", Double.valueOf(1992).equals(node(graph, "Max Planck Society").getAttribute("Founded")));
        check("with its source", "https://example.com/2".equals(node(graph, "Max Planck Society").getAttribute("Founded source")));
        check("a node without a source stays empty", node(graph, "MIT").getAttribute("Founded") == null);
        check("and so does a node that was not selected", node(graph, "Riken").getAttribute("Founded") == null);
        click(button("automatio.write"));
        waitFor("the same once more", () -> label("3 nodes have a value in the columns") != null);
        press("OK");

        // The graph, and a server that is away for a while.
        Lookup.getDefault().lookup(DataTablesController.class).clearSelection();
        perspective("Overview");
        ui(() -> {
            VisualizationController view = Lookup.getDefault().lookup(VisualizationController.class);
            view.setCustomSelection();
            view.selectNodes(new Node[] {node(graph, "Riken")});
            view.centerOnNode(node(graph, "Riken"));
            return null;
        });
        Thread.sleep(3000);
        shot("overview");
        click(button("automatio.ask"));
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("the node selected in the graph is there", lines(text("automatio.names")).equals(List.of("Riken")));
        press("Cancel");
        ui(() -> { Lookup.getDefault().lookup(VisualizationController.class).setDirectMouseSelection(); return null; });
        Component canvas = find(c -> c.isShowing() && c.getClass().getSimpleName().equals("NewtCanvasAWT"));
        check("the canvas is there", canvas != null);
        mouse(canvas, new Point(canvas.getWidth() / 2 + 5, canvas.getHeight() / 2 + 5), InputEvent.BUTTON3_DOWN_MASK);
        Component entry = waitForComponent("the entry in the graph", c -> c instanceof JMenuItem m && m.isShowing() && "Ask Automatio...".equals(m.getText()));
        shot("graph-menu");
        click(entry);
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        check("with the node under the mouse", lines(text("automatio.names")).equals(List.of("Riken")));
        ui(() -> { text("automatio.question").setText("<html><b>What is published?"); return null; });
        mode("503");
        press("Ask");
        check("the new question is the chosen one", ui(() -> ((JList<?>) find(c -> "automatio.questions".equals(c.getName()))).getSelectedIndex()) == 0);
        waitFor("the trouble to show", () -> answer().contains("automatio.ai has a problem (503)"));
        check("a question with markup is text", answer().contains("&lt;html&gt;"));
        shot("trouble");
        mode("answer");
        waitFor("the answer after the pause", () -> answer().contains("What they share"));
        mode("401");
        click(button("automatio.ask"));
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        ui(() -> { text("automatio.question").setText("Why?"); return null; });
        press("Ask");
        waitFor("the refusal", () -> answer().contains("The API key is wrong"));

        // One question goes on after a restart.
        mode("hold");
        click(button("automatio.ask"));
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
        ui(() -> { text("automatio.question").setText("What is new?"); return null; });
        press("Ask");
        waitFor("the last question to arrive", () -> state().contains("/job-4"));
    }

    private static void second() throws Exception {
        openFromMenu("Window", "Automatio");
        waitFor("the window", () -> button("automatio.ask") != null);
        JList<?> list = (JList<?>) find(c -> "automatio.questions".equals(c.getName()));
        check("the questions are still there", list.getModel().getSize() == 5);
        ui(() -> { list.setSelectedIndex(0); return null; });
        check("the last one is running", answer().contains("The agent is working"));
        mode("answer");
        waitFor("its answer", () -> answer().contains("What they share"));
        click(button("automatio.remove"));
        waitFor("the question to go", () -> list.getModel().getSize() == 4);

        ui(() -> { list.setSelectedIndex(2); return null; });
        check("an old answer can still be written", button("automatio.write").isEnabled());
        click(button("automatio.write"));
        waitFor("the word about the graph", () -> label("Open the graph first.") != null);
        press("OK");
    }

    // --- Gephi

    private static JFrame frame() {
        for (Window window : Window.getWindows()) {
            if (window instanceof JFrame frame && frame.isShowing() && frame.getJMenuBar() != null) return frame;
        }
        return null;
    }

    private static void closeDialogs() throws Exception {
        ui(() -> {
            for (Window window : Window.getWindows()) {
                if (window instanceof java.awt.Dialog && window.isShowing()) window.dispose();
            }
            return null;
        });
        Thread.sleep(1500);
    }

    private static void openFromMenu(String menu, String entry) throws Exception {
        JMenu parent = (JMenu) waitForComponent("the menu " + menu, c -> c instanceof JMenu m && menu.equals(m.getText()));
        click(parent);
        JMenuItem item = (JMenuItem) waitForComponent("the entry " + entry, c -> c instanceof JMenuItem m && m.isShowing() && entry.equals(m.getText()));
        // The action may open a modal dialog.
        EventQueue.invokeLater(() -> { MenuSelectionManager.defaultManager().clearSelectedPath(); item.doClick(); });
        Thread.sleep(1500);
    }

    private static Graph createGraph() throws Exception {
        Lookup.getDefault().lookup(ProjectController.class).newProject();
        GraphModel model = Lookup.getDefault().lookup(GraphController.class).getGraphModel();
        model.getNodeTable().addColumn("Full name", String.class);
        Graph graph = model.getGraph();
        for (int i = 0; i < NAMES.size(); i++) {
            Node node = model.factory().newNode("n" + i);
            node.setLabel(NAMES.get(i));
            node.setAttribute("Full name", "full " + NAMES.get(i));
            node.setPosition((float) (200 * Math.cos(i)), (float) (200 * Math.sin(i)));
            node.setSize(20);
            graph.addNode(node);
        }
        for (int i = 0; i < NAMES.size(); i++) {
            graph.addEdge(model.factory().newEdge(node(graph, NAMES.get(i)), node(graph, NAMES.get((i + 1) % NAMES.size())), 0, 1.0, false));
        }
        Thread.sleep(1500);
        return graph;
    }

    private static Node node(Graph graph, String label) {
        for (Node node : graph.getNodes().toArray()) {
            if (label.equals(node.getLabel())) return node;
        }
        throw new AssertionError("No node " + label);
    }

    private static void perspective(String name) throws Exception {
        PerspectiveController controller = Lookup.getDefault().lookup(PerspectiveController.class);
        for (Perspective perspective : controller.getPerspectives()) {
            if (perspective.getDisplayName().equals(name)) {
                ui(() -> { controller.selectPerspective(perspective); return null; });
            }
        }
        Thread.sleep(2500);
    }

    /** Selects rows, opens their menu with the right mouse button and chooses the entry of the plugin. */
    private static void openFromTable(Graph graph, int... nodes) throws Exception {
        perspective("Data Laboratory");
        DataTablesController tables = Lookup.getDefault().lookup(DataTablesController.class);
        Node[] selected = new Node[nodes.length];
        for (int i = 0; i < nodes.length; i++) selected[i] = node(graph, NAMES.get(nodes[i]));
        ui(() -> { tables.selectNodesTable(); return null; });
        Thread.sleep(1000);
        ui(() -> { tables.setNodeTableSelection(selected); return null; });
        JTable table = (JTable) waitForComponent("the table", c -> c instanceof JTable t && t.isShowing() && t.getRowCount() == NAMES.size());
        Rectangle row = table.getCellRect(table.getSelectedRow(), 1, true);
        mouse(table, new Point(row.x + 10, row.y + row.height / 2), InputEvent.BUTTON3_DOWN_MASK);
        Component entry = waitForComponent("the entry of the plugin", c -> c instanceof JMenuItem m && m.isShowing() && "Ask Automatio...".equals(m.getText()));
        shot("menu");
        click(entry);
        waitFor("the dialog for a question", () -> text("automatio.question") != null);
    }

    private static AbstractButton dialogButton(String text) {
        return (AbstractButton) find(c -> c instanceof AbstractButton b && b.isShowing() && text.equals(b.getText()));
    }

    // --- the components

    private static JTextComponent text(String name) {
        return (JTextComponent) find(c -> name.equals(c.getName()) && c.isShowing());
    }

    private static List<String> lines(JTextComponent text) {
        return text.getText().lines().toList();
    }

    private static AbstractButton button(String name) {
        return (AbstractButton) find(c -> name.equals(c.getName()));
    }

    private static Component label(String text) {
        return find(
                c -> c.isShowing()
                        && (c instanceof JLabel l && l.getText() != null && l.getText().contains(text)
                                || c instanceof JTextComponent t && t.getText() != null && t.getText().contains(text)));
    }

    private static String answer() {
        try {
            return ui(() -> ((JEditorPane) find(c -> "automatio.answer".equals(c.getName()))).getText());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void press(String text) throws Exception {
        click(waitForComponent("the button " + text, c -> c instanceof AbstractButton b && b.isShowing() && text.equals(b.getText())));
    }

    private static void click(Component component) throws Exception {
        mouse(component, new Point(component.getWidth() / 2, component.getHeight() / 2), InputEvent.BUTTON1_DOWN_MASK);
    }

    private static void mouse(Component component, Point point, int buttonMask) throws Exception {
        // A new window can still move after it is shown.
        Point origin = ui(component::getLocationOnScreen);
        for (Point before = null; !origin.equals(before); origin = ui(component::getLocationOnScreen)) {
            before = origin;
            Thread.sleep(300);
        }
        robot.mouseMove(origin.x + point.x - 1, origin.y + point.y);
        Thread.sleep(300);
        robot.mouseMove(origin.x + point.x, origin.y + point.y);
        if (buttonMask != 0) {
            robot.mousePress(buttonMask);
            robot.mouseRelease(buttonMask);
        }
        Thread.sleep(500);
    }

    private static Component find(Predicate<Component> isIt) {
        // The newest window first: it is in front.
        Window[] windows = Window.getWindows();
        for (int i = windows.length - 1; i >= 0; i--) {
            Component found = windows[i].isShowing() ? find(windows[i], isIt) : null;
            if (found != null) return found;
        }
        return null;
    }

    private static Component find(Container container, Predicate<Component> isIt) {
        for (Component child : container.getComponents()) {
            if (isIt.test(child)) return child;
            Component found = child instanceof Container inner ? find(inner, isIt) : null;
            if (found != null) return found;
        }
        return null;
    }

    // --- waiting and checking

    private static Component waitForComponent(String what, Predicate<Component> isIt) throws Exception {
        waitFor(what, () -> find(isIt) != null);
        return find(isIt);
    }

    private static void waitFor(String what, Callable<Boolean> isTrue) throws Exception {
        long end = System.currentTimeMillis() + 90_000;
        while (!ui(isTrue)) {
            if (System.currentTimeMillis() > end) throw new AssertionError("Waited in vain for " + what);
            Thread.sleep(200);
        }
        out.println("  ok: " + what);
    }

    private static void check(String what, boolean isTrue) {
        if (!isTrue) throw new AssertionError("Not true: " + what);
        out.println("  ok: " + what);
    }

    private static <T> T ui(Callable<T> action) throws Exception {
        if (EventQueue.isDispatchThread()) return action.call();
        FutureTask<T> task = new FutureTask<>(action);
        EventQueue.invokeLater(task);
        return task.get();
    }

    private static void mode(String mode) throws Exception {
        get("/mode/" + mode);
    }

    private static String state() throws Exception {
        return get("/state");
    }

    private static String get(String path) throws Exception {
        return HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(URI.create(proxy + path)).build(), BodyHandlers.ofString())
                .body();
    }

    private static void shot(String name) {
        try {
            Thread.sleep(600);
            Rectangle screen = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            ImageIO.write(robot.createScreenCapture(screen), "png", new File(shots, name + ".png"));
        } catch (Exception e) {
            e.printStackTrace(out);
        }
    }
}
