package marine.ui;

import java.util.List;
import java.util.Locale;
import javax.swing.table.AbstractTableModel;
import marine.model.Fish;

/** 将鱼类目录适配为只读表格，体长列保留数值类型以便按大小排序。 */
final class FishTableModel extends AbstractTableModel {
    private static final long serialVersionUID = 1L;
    private static final String[] COLUMNS = {"编号", "中文名", "学名", "科名", "栖息环境", "最大体长 (cm)"};
    private List<Fish> entries = List.of();

    void setEntries(List<Fish> entries) {
        this.entries = List.copyOf(entries);
        fireTableDataChanged();
    }

    Fish row(int index) {
        return entries.get(index);
    }

    @Override
    public int getRowCount() { return entries.size(); }

    @Override
    public int getColumnCount() { return COLUMNS.length; }

    @Override
    public String getColumnName(int column) { return COLUMNS[column]; }

    @Override
    public Class<?> getColumnClass(int column) { return column == 5 ? Double.class : String.class; }

    @Override
    public Object getValueAt(int row, int column) {
        Fish fish = entries.get(row);
        switch (column) {
            case 0: return fish.id();
            case 1: return fish.name();
            case 2: return fish.scientificName();
            case 3: return fish.family();
            case 4: return fish.habitat();
            case 5: return fish.maxLengthCm();
            default: throw new IndexOutOfBoundsException("未知列：" + column);
        }
    }

    /** 关键词可命中任一原始字段，多个词须全部命中。 */
    boolean matches(int row, String[] terms) {
        Fish fish = entries.get(row);
        String text = String.join("\n", fish.id(), fish.name(), fish.scientificName(), fish.family(),
                fish.habitat(), fish.sourceRef(), fish.description(),
                fish.maxLengthCm() == null ? "未记录" : fish.maxLengthCm().toString()).toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!text.contains(term)) {
                return false;
            }
        }
        return true;
    }
}
