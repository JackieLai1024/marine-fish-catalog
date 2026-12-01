package marine.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.text.DecimalFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import marine.model.Fish;

/** 鱼类编辑、双鱼对比和批注输入对话框。关闭或取消时保留原档案。 */
final class FishDialogs {
    private FishDialogs() {}

    static Fish edit(Component owner, Fish original) {
        JTextField name = new JTextField(original == null ? "" : original.name(), 28);
        JTextField scientific = new JTextField(original == null ? "" : original.scientificName());
        JTextField family = new JTextField(original == null ? "" : original.family());
        JTextField habitat = new JTextField(original == null ? "" : original.habitat());
        JTextField length = new JTextField(original == null || original.maxLengthCm() == null
                ? "" : original.maxLengthCm().toString());
        JTextField source = new JTextField(original == null ? "" : original.sourceRef());
        JTextArea description = textArea(original == null ? "" : original.description(), 5, 28, true);
        JPanel form = new JPanel(new GridBagLayout());
        if (original != null) {
            addField(form, 0, "编号", new JLabel(original.id()));
        }
        addField(form, 1, "中文名 *", name);
        addField(form, 2, "学名 *", scientific);
        addField(form, 3, "科名 *", family);
        addField(form, 4, "栖息环境 *", habitat);
        addField(form, 5, "最大体长 (cm)", length);
        addField(form, 6, "来源", source);
        addField(form, 7, "描述", new JScrollPane(description));
        String title = original == null ? "新增鱼类" : "编辑鱼类";
        while (JOptionPane.showConfirmDialog(owner, form, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                Double centimeters = length.getText().isBlank() ? null : Double.valueOf(length.getText().strip());
                String id = original == null ? "F-" + UUID.randomUUID().toString().replace("-", "")
                        .substring(0, 12).toUpperCase(Locale.ROOT) : original.id();
                long version = original == null ? 1 : original.version();
                return new Fish(id, version, name.getText(), scientific.getText(), family.getText(),
                        habitat.getText(), centimeters, source.getText(), description.getText(), List.of());
            } catch (NumberFormatException exception) {
                showError(owner, "体长请输入数字，未知时留空。");
            } catch (IllegalArgumentException exception) {
                showError(owner, exception.getMessage());
            }
        }
        return null;
    }

    /** 打开并排对比窗口。若表格恰好选中两条，则将它们设为默认选项。 */
    static void compare(Component owner, List<Fish> fish, List<Fish> preferred) {
        JComboBox<Fish> left = choices(fish);
        JComboBox<Fish> right = choices(fish);
        if (!preferred.isEmpty()) {
            left.setSelectedItem(preferred.get(0));
        }
        right.setSelectedIndex(left.getSelectedIndex() == 0 ? 1 : 0);
        if (preferred.size() == 2) {
            right.setSelectedItem(preferred.get(1));
        }
        JTextArea leftDetail = textArea("", 14, 30, false);
        JTextArea rightDetail = textArea("", 14, 30, false);
        JLabel summary = new JLabel();
        Runnable update = () -> {
            Fish a = (Fish) left.getSelectedItem();
            Fish b = (Fish) right.getSelectedItem();
            leftDetail.setText(describe(a));
            rightDetail.setText(describe(b));
            leftDetail.setCaretPosition(0);
            rightDetail.setCaretPosition(0);
            if (a.id().equals(b.id())) {
                summary.setText("请选择两条不同的鱼类档案。");
            } else if (a.maxLengthCm() == null || b.maxLengthCm() == null) {
                summary.setText("至少一条档案的体长未记录。");
            } else {
                double difference = Math.abs(a.maxLengthCm() - b.maxLengthCm());
                summary.setText("最大体长差  " + new DecimalFormat("0.##").format(difference) + " cm");
            }
        };
        left.addActionListener(event -> update.run());
        right.addActionListener(event -> update.run());
        update.run();
        JPanel columns = new JPanel(new GridLayout(1, 2, 14, 0));
        columns.add(comparisonColumn(left, leftDetail));
        columns.add(comparisonColumn(right, rightDetail));
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.add(columns, BorderLayout.CENTER);
        panel.add(summary, BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(690, 350));
        JOptionPane.showMessageDialog(owner, panel, "双鱼对比", JOptionPane.PLAIN_MESSAGE);
    }

    private static JComboBox<Fish> choices(List<Fish> fish) {
        JComboBox<Fish> choices = new JComboBox<>(fish.toArray(new Fish[0]));
        choices.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                Fish entry = (Fish) value;
                String label = entry == null ? "" : entry.id() + "  " + entry.name();
                return super.getListCellRendererComponent(list, label, index, selected, focused);
            }
        });
        return choices;
    }

    private static JPanel comparisonColumn(JComboBox<Fish> selector, JTextArea detail) {
        JPanel column = new JPanel(new BorderLayout(0, 8));
        column.add(selector, BorderLayout.NORTH);
        column.add(new JScrollPane(detail), BorderLayout.CENTER);
        return column;
    }

    static String describe(Fish fish) {
        return "编号      " + fish.id() + "\n学名      " + fish.scientificName() + "\n科名      " + fish.family()
                + "\n栖息      " + fish.habitat() + "\n体长      " + lengthText(fish.maxLengthCm())
                + "\n\n描述\n" + (fish.description().isBlank() ? "未填写" : fish.description())
                + "\n\n来源\n" + (fish.sourceRef().isBlank() ? "未填写" : fish.sourceRef());
    }

    static String lengthText(Double length) {
        return length == null ? "未记录" : new DecimalFormat("0.##").format(length) + " cm";
    }

    static String note(Component owner, Fish fish) {
        JTextArea area = textArea("", 5, 32, true);
        while (JOptionPane.showConfirmDialog(owner, new JScrollPane(area), "批注 · " + fish.name(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            String text = area.getText().strip();
            if (!text.isEmpty() && text.length() <= 500) {
                return text;
            }
            showError(owner, "批注须填写 1～500 字符。");
        }
        return null;
    }

    static JTextArea textArea(String value, int rows, int columns, boolean editable) {
        JTextArea area = new JTextArea(value, rows, columns);
        area.setFont(new JLabel().getFont());
        area.setEditable(editable);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder(7, 8, 7, 8));
        return area;
    }

    static void addField(JPanel form, int row, String name, Component input) {
        GridBagConstraints label = new GridBagConstraints();
        label.gridy = row;
        label.anchor = GridBagConstraints.NORTHWEST;
        label.insets = new Insets(6, 1, 6, 12);
        form.add(new JLabel(name), label);
        GridBagConstraints field = new GridBagConstraints();
        field.gridx = 1;
        field.gridy = row;
        field.weightx = 1;
        field.fill = GridBagConstraints.HORIZONTAL;
        field.insets = new Insets(3, 0, 3, 1);
        form.add(input, field);
    }

    static void showError(Component owner, String message) {
        JOptionPane.showMessageDialog(owner, message, "操作提示", JOptionPane.ERROR_MESSAGE);
    }
}
