package marine.io;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 一条带类型的消息。文本字段转义后可放在同一行，Socket 额外使用长度前缀划分消息。 */
public final class Packet {
    private static final int MAX_FRAME_BYTES = 16 * 1024 * 1024;
    private final String type;
    private final List<String> fields;

    public Packet(String type, List<String> fields) {
        if (!type.matches("[A-Z_]+")) {
            throw new IllegalArgumentException("消息类型无效");
        }
        this.type = type;
        this.fields = List.copyOf(fields);
    }

    public String type() { return type; }
    public List<String> fields() { return fields; }

    public static Packet of(String type, String... fields) {
        return new Packet(type, List.of(fields));
    }

    public void requireFields(int expectedCount) {
        if (fields.size() != expectedCount) {
            throw new IllegalArgumentException("消息字段数量不正确");
        }
    }

    public String field(int index) {
        return fields.get(index);
    }

    /** 将制表符、换行和反斜杠转义，保留字段中的原始文本。 */
    public String encode() {
        StringBuilder line = new StringBuilder(type);
        for (String field : fields) {
            line.append('\t').append(field.replace("\\", "\\\\").replace("\t", "\\t")
                    .replace("\r", "\\r").replace("\n", "\\n"));
        }
        return line.toString();
    }

    /** 从一行文本还原字段，末尾的空字段也会保留。 */
    public static Packet decode(String line) {
        String[] parts = line.split("\t", -1);
        List<String> fields = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            fields.add(unescape(parts[i]));
        }
        return new Packet(parts[0], fields);
    }

    private static String unescape(String field) {
        StringBuilder result = new StringBuilder(field.length());
        for (int i = 0; i < field.length(); i++) {
            char character = field.charAt(i);
            if (character != '\\') {
                result.append(character);
                continue;
            }
            if (++i == field.length()) {
                throw new IllegalArgumentException("字段转义不完整");
            }
            switch (field.charAt(i)) {
                case 't': result.append('\t'); break;
                case 'r': result.append('\r'); break;
                case 'n': result.append('\n'); break;
                case '\\': result.append('\\'); break;
                default: throw new IllegalArgumentException("字段包含未知转义");
            }
        }
        return result.toString();
    }

    /** 先验证报文长度，再分配缓冲区。连接结束时由输入流抛出 IOException。 */
    public static Packet readFrom(DataInputStream input) throws IOException {
        int size = input.readInt();
        if (size < 1 || size > MAX_FRAME_BYTES) {
            throw new IOException("消息长度超出范围");
        }
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return decode(new String(bytes, StandardCharsets.UTF_8));
    }

    /** 发送一条完整消息。同一输出流须由同一个写线程调用。 */
    public void writeTo(DataOutputStream output) throws IOException {
        byte[] bytes = encode().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FRAME_BYTES) {
            throw new IOException("消息长度超出范围");
        }
        output.writeInt(bytes.length);
        output.write(bytes);
        output.flush();
    }
}
