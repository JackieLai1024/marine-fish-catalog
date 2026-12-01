package marine.io;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import marine.model.Fish;
import marine.model.FishNote;

/** 读写 UTF-8 原生档案文件。文件包含档案的所有字段、版本和批注。 */
public final class CatalogFile {
    public static final int MAX_FISH = 1000;
    private static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    private static final String HEADER = "MARINE_FISH_CATALOG\t1";
    private static final String SOURCE_HEADER = "id|nameCn|scientificName|family|habitat|maxLengthCm|sourceRef|description";
    private static final int FISH_FIELDS = 9;

    private CatalogFile() {}

    /** 读取随程序打包的原始鱼类数据，支持从任意工作目录启动。 */
    public static List<Fish> loadSeed() throws IOException {
        try (InputStream input = CatalogFile.class.getResourceAsStream("/fish_real.txt")) {
            if (input == null) {
                throw new IOException("程序中缺少初始数据 fish_real.txt");
            }
            return decode(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** 读取并完整验证文件。校验出错时，调用方可以保留当前目录。 */
    public static List<Fish> load(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new IOException("档案文件不能超过 4 MB");
        }
        return decode(Files.readString(path, StandardCharsets.UTF_8));
    }

    /** 保存一份完整的档案快照，同样用于备份和服务器自动保存。 */
    public static void save(Path path, List<Fish> fish) throws IOException {
        writeText(path, encode(fish));
    }

    /** 生成可写入文件或发送给客户端的完整档案文本。 */
    public static String encode(List<Fish> fish) throws IOException {
        if (fish.size() > MAX_FISH) {
            throw new IOException("目录最多保存 " + MAX_FISH + " 条鱼类档案");
        }
        StringBuilder text = new StringBuilder(HEADER).append('\n');
        for (Fish entry : fish) {
            text.append(encodeFish(entry).encode()).append('\n');
        }
        String result = text.toString();
        if (result.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new IOException("档案文件不能超过 4 MB");
        }
        return result;
    }

    /** 拒绝未知文件版本、重复编号和格式错误的记录，并在错误中指出对应行。 */
    public static List<Fish> decode(String text) throws IOException {
        if (text.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
            throw new IOException("档案文件不能超过 4 MB");
        }
        List<String> lines = text.lines().collect(Collectors.toList());
        String header = lines.isEmpty() ? "" : lines.get(0).replaceFirst("^\uFEFF", "");
        boolean original = SOURCE_HEADER.equals(header);
        if (!original && !HEADER.equals(header)) {
            throw new IOException("无法识别档案文件的格式或版本");
        }
        if (lines.size() - 1 > MAX_FISH) {
            throw new IOException("目录最多保存 " + MAX_FISH + " 条鱼类档案");
        }
        Set<String> ids = new HashSet<>();
        List<Fish> fish = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            try {
                Fish entry = original ? decodeSourceRow(lines.get(i)) : decodeFish(Packet.decode(lines.get(i)));
                if (!ids.add(entry.id())) {
                    throw new IllegalArgumentException("鱼类编号重复");
                }
                fish.add(entry);
            } catch (IllegalArgumentException | DateTimeParseException exception) {
                throw new IOException("档案第 " + (i + 1) + " 行有误：" + exception.getMessage(), exception);
            }
        }
        return List.copyOf(fish);
    }

    private static Fish decodeSourceRow(String line) {
        String[] fields = line.split("\\|", 8);
        if (fields.length != 8) {
            throw new IllegalArgumentException("原始数据需要 8 个字段");
        }
        return new Fish(fields[0], 1, fields[1], fields[2], fields[3], fields[4], parseLength(fields[5]),
                fields[6], fields[7], List.of());
    }

    private static Double parseLength(String text) {
        return text.isBlank() ? null : Double.valueOf(text);
    }

    public static Packet encodeFish(Fish fish) {
        String length = fish.maxLengthCm() == null ? "" : fish.maxLengthCm().toString();
        List<String> fields = new ArrayList<>(List.of(fish.id(), Long.toString(fish.version()), fish.name(),
                fish.scientificName(), fish.family(), fish.habitat(), length, fish.sourceRef(), fish.description()));
        for (FishNote note : fish.notes()) {
            fields.add(note.author());
            fields.add(note.time().toString());
            fields.add(note.text());
        }
        return new Packet("FISH", fields);
    }

    public static Fish decodeFish(Packet packet) {
        int noteFields = packet.fields().size() - FISH_FIELDS;
        if (!"FISH".equals(packet.type()) || noteFields < 0 || noteFields % 3 != 0
                || noteFields / 3 > Fish.MAX_NOTES) {
            throw new IllegalArgumentException("鱼类档案字段不完整或批注数量超限");
        }
        List<FishNote> notes = new ArrayList<>();
        for (int i = FISH_FIELDS; i < packet.fields().size(); i += 3) {
            notes.add(new FishNote(packet.field(i), Instant.parse(packet.field(i + 1)), packet.field(i + 2)));
        }
        return new Fish(packet.field(0), Long.parseLong(packet.field(1)), packet.field(2), packet.field(3),
                packet.field(4), packet.field(5), parseLength(packet.field(6)), packet.field(7), packet.field(8), notes);
    }

    /** 先写同目录临时文件，再替换目标文件，避免序列化失败时截断旧档案。 */
    public static void writeText(Path path, String text) throws IOException {
        Path target = path.toAbsolutePath().normalize();
        Path temporary = Files.createTempFile(target.getParent(), ".marine-", ".tmp");
        try {
            Files.writeString(temporary, text, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
