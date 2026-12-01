package marine.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import marine.model.Fish;
import marine.model.FishNote;

/** 右侧档案详情和实时批注。 */
final class FishDetailsPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final JLabel name = new JLabel("未选择档案");
    private final JLabel noteTitle = new JLabel("批注");
    private final JTextArea details = FishDialogs.textArea("", 8, 26, false);
    private final JTextArea notes = FishDialogs.textArea("", 5, 26, false);
    private final JButton add = new JButton("添加批注");

    FishDetailsPanel(Runnable writeNote) {
        super(new BorderLayout(0, 8));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        name.setFont(name.getFont().deriveFont(Font.BOLD, 19f));
        name.setBorder(BorderFactory.createEmptyBorder(1, 1, 3, 0));
        name.setHorizontalAlignment(SwingConstants.LEADING);
        add(name, BorderLayout.NORTH);
        JPanel notePanel = new JPanel(new BorderLayout(0, 5));
        JPanel noteBar = new JPanel(new BorderLayout());
        noteBar.add(noteTitle, BorderLayout.WEST);
        JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttonBar.add(add);
        add.addActionListener(event -> writeNote.run());
        noteBar.add(buttonBar, BorderLayout.EAST);
        notePanel.add(noteBar, BorderLayout.NORTH);
        notePanel.add(new JScrollPane(notes), BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(details), notePanel);
        split.setBorder(null);
        split.setResizeWeight(0.68);
        split.setDividerSize(6);
        add(split, BorderLayout.CENTER);
        setMinimumSize(new Dimension(260, 250));
    }

    void display(Fish fish, boolean canAnnotate) {
        name.setText(fish == null ? "未选择档案" : fish.name());
        name.setToolTipText(fish == null ? null : fish.name());
        details.setText(fish == null ? "在名录中选择一条鱼类档案。" : FishDialogs.describe(fish));
        details.setCaretPosition(0);
        noteTitle.setText(fish == null ? "批注" : "批注（" + fish.notes().size() + "）");
        StringBuilder text = new StringBuilder();
        if (fish != null) {
            for (FishNote note : fish.notes()) {
                text.append(TIME.format(note.time())).append("  ").append(note.author()).append('\n')
                        .append(note.text()).append("\n\n");
            }
        }
        notes.setText(text.length() == 0 ? "暂无批注" : text.toString());
        notes.setCaretPosition(notes.getDocument().getLength());
        add.setEnabled(fish != null && canAnnotate);
    }
}
