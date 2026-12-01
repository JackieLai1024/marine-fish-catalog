package marine.ui;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.RowSorter.SortKey;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import marine.io.CatalogFile;
import marine.model.Fish;

/** 验证 Swing 视图与文件菜单间的连接，尤其是排序后选中及导出行号的映射。 */
public final class SwingSmokeTest {
    private SwingSmokeTest() {}

    public static void run(Path temp, List<Fish> seed) throws Exception {
        AtomicReference<MainFrame> window = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ClientMain.configureSwing();
            MainFrame frame = new MainFrame(seed);
            window.set(frame);
            frame.setVisible(true);
        });
        MainFrame frame = window.get();
        Path csv = temp.resolve("sorted-search.csv");
        Path saved = temp.resolve("swing-saved.fish");
        Path backup = temp.resolve("swing-backup.fish");
        Path source = temp.resolve("swing-load.fish");
        CatalogFile.save(source, List.of(seed.get(0)));
        try {
            SwingUtilities.invokeAndWait(() -> {
                JTable table = components(frame, JTable.class).get(0);
                JTextField search = components(frame, JTextField.class).stream()
                        .filter(field -> field.getColumns() == 19).findFirst().orElseThrow();
                check(table.getRowCount() == 10, "table initial rows");
                capture(frame, temp.resolve("ui-preview.png"));
                search.setText("鲷科");
                table.getRowSorter().setSortKeys(List.of(new SortKey(5, SortOrder.DESCENDING)));
                check(table.getRowCount() == 3 && "真鲷".equals(table.getValueAt(0, 1)), "query and numeric sort");
                table.setRowSelectionInterval(0, 0);
                check(components(frame, JTextArea.class).stream().anyMatch(area -> area.getText().contains("Pagrus major")),
                        "table selection shows correct details");
                table.setRowSelectionInterval(0, 1);
                runDialog(frame, () -> click(frame, 1, "双鱼对比"), dialog -> {
                    if (components(dialog, JComboBox.class).size() != 2) {
                        return false;
                    }
                    check(components(dialog, JTextArea.class).stream().anyMatch(area -> area.getText().contains("Pagrus major")),
                            "compare shows selected entries");
                    dialog.dispose();
                    return true;
                });
                chooseFile(frame, "导出当前视图 (CSV)…", csv);
                chooseFile(frame, "保存档案", saved);
                chooseFile(frame, "备份档案…", backup);
                chooseFile(frame, "加载档案…", source);
                check(table.getRowCount() == 1, "file load replaces table and clears query");
                runDialog(frame, () -> click(frame, 0, "从备份恢复…"), dialog -> {
                    if (pick(dialog, backup)) {
                        return false;
                    }
                    List<JOptionPane> prompts = components(dialog, JOptionPane.class);
                    if (prompts.isEmpty()) {
                        return false;
                    }
                    prompts.get(0).setValue(JOptionPane.YES_OPTION);
                    return true;
                });
                check(table.getRowCount() == 10, "backup restores table");
                runDialog(frame, () -> click(frame, 1, "新增"), dialog -> {
                    List<JTextField> fields = components(dialog, JTextField.class);
                    if (fields.size() != 6) {
                        return false;
                    }
                    fields.get(0).setText("验收鱼");
                    fields.get(1).setText("OOP Demo");
                    fields.get(2).setText("验收科");
                    fields.get(3).setText("近岸");
                    components(dialog, JOptionPane.class).get(0).setValue(JOptionPane.OK_OPTION);
                    return true;
                });
                check(table.getRowCount() == 11 && "验收鱼".equals(table.getValueAt(table.getSelectedRow(), 1)),
                        "add via form and select new entry");
                runDialog(frame, () -> click(frame, 1, "编辑"), dialog -> {
                    components(dialog, JTextField.class).get(0).setText("验收修改");
                    components(dialog, JOptionPane.class).get(0).setValue(JOptionPane.OK_OPTION);
                    return true;
                });
                check("验收修改".equals(table.getValueAt(table.getSelectedRow(), 1)), "edit selected view row");
                runDialog(frame, () -> click(frame, 1, "删除"), dialog -> {
                    components(dialog, JOptionPane.class).get(0).setValue(JOptionPane.YES_OPTION);
                    return true;
                });
                check(table.getRowCount() == 10, "delete via confirmation dialog");
            });
            String results = Files.readString(csv);
            check(results.indexOf("F0002") >= 0 && results.indexOf("F0002") < results.indexOf("F0003")
                    && results.indexOf("F0003") < results.indexOf("F0005")
                    && !results.contains("F0001"), "file menu exports visible rows in sorted order");
            check(CatalogFile.load(saved).size() == 10 && CatalogFile.load(backup).size() == 10,
                    "save and backup include all entries despite active filter");
            System.out.println("PASS: Swing CRUD, numeric sorting, details, comparison, save, export, load and restore");
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
        }
    }

    private static void chooseFile(MainFrame frame, String menuName, Path path) {
        runDialog(frame, () -> click(frame, 0, menuName), dialog -> pick(dialog, path));
    }

    private static boolean pick(JDialog dialog, Path path) {
        List<JFileChooser> choosers = components(dialog, JFileChooser.class);
        if (choosers.isEmpty()) {
            return false;
        }
        JFileChooser chooser = choosers.get(0);
        chooser.setSelectedFile(path.toFile());
        chooser.approveSelection();
        return true;
    }

    private static void click(MainFrame frame, int menu, String name) {
        for (Component component : frame.getJMenuBar().getMenu(menu).getMenuComponents()) {
            if (component instanceof JMenuItem && name.equals(((JMenuItem) component).getText())) {
                ((JMenuItem) component).doClick();
                return;
            }
        }
        throw new AssertionError("Menu item missing: " + name);
    }

    /** Swing 模态窗口运行自己的事件循环，计时器可在窗口出现后操作控件。 */
    private static void runDialog(MainFrame frame, Runnable open, java.util.function.Predicate<JDialog> complete) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        long deadline = System.nanoTime() + 8_000_000_000L;
        Timer timer = new Timer(75, null);
        timer.addActionListener(event -> {
            try {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("Dialog did not complete");
                }
                for (Window child : frame.getOwnedWindows()) {
                    if (child instanceof JDialog && child.isShowing() && complete.test((JDialog) child)) {
                        timer.stop();
                        return;
                    }
                }
            } catch (Throwable exception) {
                failure.set(exception);
                timer.stop();
                for (Window child : frame.getOwnedWindows()) {
                    child.dispose();
                }
            }
        });
        timer.start();
        try {
            open.run();
        } finally {
            timer.stop();
        }
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }

    private static void capture(MainFrame frame, Path path) {
        BufferedImage image = new BufferedImage(frame.getRootPane().getWidth(), frame.getRootPane().getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            frame.getRootPane().printAll(graphics);
            ImageIO.write(image, "png", path.toFile());
        } catch (java.io.IOException exception) {
            throw new AssertionError(exception);
        } finally {
            graphics.dispose();
        }
    }

    private static <T extends Component> List<T> components(Component root, Class<T> type) {
        List<T> result = new ArrayList<>();
        visit(root, component -> {
            if (type.isInstance(component)) {
                result.add(type.cast(component));
            }
        });
        return result;
    }

    private static void visit(Component root, Consumer<Component> consumer) {
        consumer.accept(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                visit(child, consumer);
            }
        }
    }

    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }
}
