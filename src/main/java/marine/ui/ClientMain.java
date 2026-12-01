package marine.ui;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.plaf.FontUIResource;
import marine.io.CatalogFile;
import marine.model.Fish;

/** 读取课程数据，在 Swing 事件分派线程创建主窗口。 */
public final class ClientMain {
    private ClientMain() {}

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            configureSwing();
            try {
                List<Fish> source = CatalogFile.loadSeed();
                new MainFrame(source).setVisible(true);
            } catch (IOException exception) {
                JOptionPane.showMessageDialog(null, exception.getMessage(), "启动失败", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    /** 保留系统控件外观，并为中文目录统一使用便于阅读的字体。 */
    static void configureSwing() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | UnsupportedLookAndFeelException exception) {
            // 系统主题不可用时继续使用 Swing 的默认主题。
        }
        String[] fonts = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        String family = Arrays.asList(fonts).contains("Microsoft YaHei UI") ? "Microsoft YaHei UI" : Font.SANS_SERIF;
        FontUIResource font = new FontUIResource(family, Font.PLAIN, 13);
        for (Object key : new ArrayList<>(UIManager.getLookAndFeelDefaults().keySet())) {
            if (UIManager.get(key) instanceof FontUIResource) {
                UIManager.put(key, font);
            }
        }
    }
}
