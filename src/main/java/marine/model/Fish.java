package marine.model;

import java.util.List;
import java.util.Objects;

/** 一条不可变的鱼类档案。编号用于定位记录，版本用于判断编辑表单是否已经过时。 */
public final class Fish {
    public static final int MAX_NOTES = 100;

    private final String id;
    private final long version;
    private final String name;
    private final String scientificName;
    private final String family;
    private final String habitat;
    private final Double maxLengthCm;
    private final String sourceRef;
    private final String description;
    private final List<FishNote> notes;

    /**
     * 创建档案时统一校验表单、文件和网络传来的数据。
     *
     * @param maxLengthCm 最大体长（厘米），未知时传入 {@code null}
     * @throws IllegalArgumentException 字段、版本或体长超出允许范围
     */
    public Fish(String id, long version, String name, String scientificName, String family,
                String habitat, Double maxLengthCm, String sourceRef, String description,
                List<FishNote> notes) {
        if (!id.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new IllegalArgumentException("档案编号无效");
        }
        if (version < 1 || version == Long.MAX_VALUE) {
            throw new IllegalArgumentException("档案版本无效");
        }
        if (maxLengthCm != null && (!Double.isFinite(maxLengthCm) || maxLengthCm <= 0 || maxLengthCm > 5000)) {
            throw new IllegalArgumentException("最大体长须大于 0 且不超过 5000 cm");
        }
        if (notes.size() > MAX_NOTES) {
            throw new IllegalArgumentException("每条档案最多保存 " + MAX_NOTES + " 条批注");
        }
        this.id = id;
        this.version = version;
        this.name = requiredText(name, "中文名", 60);
        this.scientificName = requiredText(scientificName, "学名", 100);
        this.family = requiredText(family, "科名", 60);
        this.habitat = requiredText(habitat, "栖息环境", 80);
        this.maxLengthCm = maxLengthCm;
        this.sourceRef = limitedText(sourceRef, "来源", 500);
        this.description = limitedText(description, "描述", 1600);
        this.notes = List.copyOf(notes);
    }

    public String id() { return id; }
    public long version() { return version; }
    public String name() { return name; }
    public String scientificName() { return scientificName; }
    public String family() { return family; }
    public String habitat() { return habitat; }
    public Double maxLengthCm() { return maxLengthCm; }
    public String sourceRef() { return sourceRef; }
    public String description() { return description; }
    public List<FishNote> notes() { return notes; }

    /** 返回带有新版本和批注的档案副本，供目录提交变更时使用。 */
    public Fish revised(long newVersion, List<FishNote> newNotes) {
        return new Fish(id, newVersion, name, scientificName, family, habitat, maxLengthCm,
                sourceRef, description, newNotes);
    }

    static String requiredText(String value, String fieldName, int limit) {
        String trimmed = Objects.requireNonNull(value).strip();
        if (trimmed.isEmpty() || trimmed.length() > limit) {
            throw new IllegalArgumentException(fieldName + "须填写 1～" + limit + " 字符");
        }
        return trimmed;
    }

    private static String limitedText(String value, String fieldName, int limit) {
        String trimmed = value.strip();
        if (trimmed.length() > limit) {
            throw new IllegalArgumentException(fieldName + "不能超过 " + limit + " 字符");
        }
        return trimmed;
    }
}
