package marine.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import marine.io.CatalogFile;
import marine.model.Fish;
import marine.model.FishNote;

/** 管理内存档案、版本校验以及可选的自动保存。每次调用至多提交一次变更。 */
public final class Catalog {
    private final Path autoSavePath;
    private Map<String, Fish> entries = new LinkedHashMap<>();
    private long version;

    /** @param autoSavePath 服务器档案路径，本地手动保存模式传入 {@code null} */
    public Catalog(List<Fish> initial, Path autoSavePath) {
        this.autoSavePath = autoSavePath;
        for (Fish fish : initial) {
            if (entries.putIfAbsent(fish.id(), fish) != null) {
                throw new IllegalArgumentException("鱼类编号重复：" + fish.id());
            }
            version = Math.max(version, fish.version());
        }
    }

    public synchronized List<Fish> snapshot() {
        return List.copyOf(entries.values());
    }

    public synchronized long version() {
        return version;
    }

    public synchronized void add(Fish fish) throws IOException {
        if (entries.containsKey(fish.id())) {
            throw new IllegalArgumentException("鱼类编号已存在：" + fish.id());
        }
        Map<String, Fish> next = new LinkedHashMap<>(entries);
        next.put(fish.id(), fish.revised(version + 1, List.of()));
        commit(next);
    }

    /** 按表单打开时的版本更新档案，防止覆盖其他人刚提交的修改。 */
    public synchronized void update(Fish fish) throws IOException {
        Fish current = requireVersion(fish.id(), fish.version());
        Map<String, Fish> next = new LinkedHashMap<>(entries);
        next.put(fish.id(), fish.revised(version + 1, current.notes()));
        commit(next);
    }

    public synchronized void delete(String id, long expectedVersion) throws IOException {
        requireVersion(id, expectedVersion);
        Map<String, Fish> next = new LinkedHashMap<>(entries);
        next.remove(id);
        commit(next);
    }

    /** 在当前档案上追加批注，每次都基于服务器持有的最新批注列表。 */
    public synchronized void addNote(String id, FishNote note) throws IOException {
        Fish current = requireFish(id);
        List<FishNote> notes = new ArrayList<>(current.notes());
        notes.add(note);
        Map<String, Fish> next = new LinkedHashMap<>(entries);
        next.put(id, current.revised(version + 1, notes));
        commit(next);
    }

    /** 按目录版本执行整库恢复。为载入的档案重新编号版本，使旧编辑表单失效。 */
    public synchronized void replace(List<Fish> fish, long expectedVersion) throws IOException {
        if (version != expectedVersion) {
            throw new IllegalArgumentException("目录已有新修改，请检查最新数据后重新选择文件");
        }
        Map<String, Fish> next = new LinkedHashMap<>();
        for (Fish entry : fish) {
            if (next.putIfAbsent(entry.id(), entry.revised(version + 1, entry.notes())) != null) {
                throw new IllegalArgumentException("鱼类编号重复：" + entry.id());
            }
        }
        commit(next);
    }

    private Fish requireFish(String id) {
        Fish fish = entries.get(id);
        if (fish == null) {
            throw new IllegalArgumentException("该档案已被删除或替换，请刷新选择");
        }
        return fish;
    }

    private Fish requireVersion(String id, long expected) {
        Fish fish = requireFish(id);
        if (fish.version() != expected) {
            throw new IllegalArgumentException("该档案已有新修改，请重新打开编辑窗口");
        }
        return fish;
    }

    private void commit(Map<String, Fish> next) throws IOException {
        List<Fish> snapshot = List.copyOf(next.values());
        // 磁盘写入成功后才发布内存状态。保存失败时，可以基于旧状态重试。
        if (autoSavePath == null) {
            CatalogFile.encode(snapshot);
        } else {
            CatalogFile.save(autoSavePath, snapshot);
        }
        entries = next;
        version++;
    }
}
