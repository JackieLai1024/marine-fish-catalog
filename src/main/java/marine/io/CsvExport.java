package marine.io;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.StringJoiner;
import marine.model.Fish;

/** 将调用方给定的行按原顺序导出为 UTF-8 CSV，供表格软件查看。 */
public final class CsvExport {
    private CsvExport() {}

    public static void save(Path path, List<Fish> rows) throws IOException {
        StringBuilder csv = new StringBuilder("\uFEFF编号,中文名,学名,科名,栖息环境,最大体长(cm),来源,描述,批注数\r\n");
        for (Fish fish : rows) {
            StringJoiner row = new StringJoiner(",");
            row.add(cell(fish.id())).add(cell(fish.name())).add(cell(fish.scientificName()))
                    .add(cell(fish.family())).add(cell(fish.habitat()))
                    .add(fish.maxLengthCm() == null ? "" : fish.maxLengthCm().toString())
                    .add(cell(fish.sourceRef())).add(cell(fish.description()))
                    .add(Integer.toString(fish.notes().size()));
            csv.append(row).append("\r\n");
        }
        CatalogFile.writeText(path, csv.toString());
    }

    private static String cell(String value) {
        String trimmed = value.stripLeading();
        // 表格软件可能将这些前缀解释为公式，添加文本标记可避免执行用户输入。
        if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) {
            value = "'" + value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }
}
