package marine.server;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import marine.client.ClientConnection;
import marine.io.CatalogFile;
import marine.io.CsvExport;
import marine.io.Packet;
import marine.model.Fish;
import marine.model.Role;
import marine.service.Catalog;

/** 用真实 TCP 回环连接覆盖文件往返、角色权限、并发冲突和批注持久化。 */
public final class SmokeTest {
    private SmokeTest() {}

    public static void main(String[] args) throws Exception {
        Path temp = Path.of(args[0]);
        List<Fish> seed = verifyFiles(temp);
        verifyCollaboration(temp, seed);
        if (args.length > 1 && "gui".equals(args[1])) {
            marine.ui.SwingSmokeTest.run(temp, seed);
        }
        System.out.println("PASS: fish data, files, CSV, TCP sync, permissions, stale edits, notes, chat and restart");
    }

    private static List<Fish> verifyFiles(Path temp) throws IOException {
        List<Fish> seed = CatalogFile.loadSeed();
        check(seed.size() == 10 && seed.get(0).id().equals("F0001"), "source IDs and count");
        check(seed.get(8).maxLengthCm() == null && seed.get(9).maxLengthCm() == null, "missing lengths");
        check(seed.get(0).sourceRef().contains("382473-fishdb"), "source URL");
        Catalog local = new Catalog(seed, null);
        Fish draft = new Fish("FTEST", 1, "测试鱼", "Test fish", "测试科", "礁区", null,
                "https://example.com/fish", "第一行\n制表符\t及反斜杠\\，逗号,和引号\"", List.of());
        local.add(draft);
        Path backup = temp.resolve("backup.fish");
        CatalogFile.save(backup, local.snapshot());
        Fish restored = find(CatalogFile.load(backup), "FTEST");
        check(restored.description().equals(draft.description()) && restored.maxLengthCm() == null, "file round trip");
        local.update(renamed(restored, "测试修改"));
        check(find(local.snapshot(), "FTEST").name().equals("测试修改"), "local update");
        local.delete("FTEST", find(local.snapshot(), "FTEST").version());
        check(local.snapshot().size() == 10, "local delete");
        local.replace(CatalogFile.load(backup), local.version());
        check(find(local.snapshot(), "FTEST").name().equals("测试鱼"), "backup restore");
        Path csv = temp.resolve("results.csv");
        CsvExport.save(csv, List.of(restored, seed.get(0)));
        String text = Files.readString(csv, StandardCharsets.UTF_8);
        check(text.charAt(0) == '\uFEFF' && text.indexOf("FTEST") < text.indexOf("F0001")
                && !text.contains("F0002") && text.contains("引号\"\""), "CSV order, quoting and encoding");
        expectIo(() -> CatalogFile.decode("broken\n"));
        Catalog invalidTarget = new Catalog(seed, temp.resolve("missing-folder/catalog.fish"));
        expectIo(() -> invalidTarget.update(renamed(seed.get(0), "保存失败")));
        check(invalidTarget.snapshot().get(0).name().equals(seed.get(0).name()), "failed save keeps old state");
        return seed;
    }

    private static void verifyCollaboration(Path temp, List<Fish> seed) throws Exception {
        Path data = temp.resolve("server.fish");
        Catalog catalog = new Catalog(seed, data);
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        try (CollaborationServer server = new CollaborationServer(InetAddress.getByName("127.0.0.1"), 0, catalog, log)) {
            Thread listener = new Thread(() -> {
                try {
                    server.serve();
                } catch (IOException exception) {
                    throw new AssertionError(exception);
                }
            }, "smoke-server");
            listener.setDaemon(true);
            listener.start();
            int port = server.port();
            expectIo(() -> ClientConnection.connect("127.0.0.1", port, "viewer",
                    server.demoPassword(Role.ADMIN)).close());
            try (Peer admin = new Peer(port, "admin", server.demoPassword(Role.ADMIN));
                 Peer editor = new Peer(port, "editor", server.demoPassword(Role.EDITOR));
                 Peer viewer = new Peer(port, "viewer", server.demoPassword(Role.VIEWER))) {
                check(admin.link.role() == Role.ADMIN && editor.link.role() == Role.EDITOR
                        && viewer.link.role() == Role.VIEWER, "server-assigned roles");
                check(viewer.link.initialFish().size() == 10, "initial server snapshot");
                Fish original = admin.link.initialFish().get(0);
                Fish draft = renamed(original, "协作更新");
                viewer.send(fishRequest("UPDATE", draft));
                check(viewer.take("ERROR").field(1).contains("权限"), "viewer cannot modify via protocol");
                editor.send(fishRequest("UPDATE", draft));
                Fish updated = find(state(admin), original.id());
                check(updated.name().equals("协作更新") && updated.version() > original.version(), "update broadcast");
                state(editor);
                state(viewer);
                check(editor.take("OK").field(0).equals("UPDATE"), "update confirmation");
                admin.send(fishRequest("UPDATE", renamed(original, "旧编辑")));
                check(admin.take("ERROR").field(1).contains("新修改"), "conflicting edit rejected");
                editor.send(Packet.of("DELETE", draft.id(), Long.toString(updated.version())));
                check(editor.take("ERROR").field(1).contains("权限"), "editor cannot delete via protocol");

                editor.send(Packet.of("NOTE", draft.id(), "编辑员批注\n第二行"));
                List<Fish> annotated = state(admin);
                state(editor);
                state(viewer);
                editor.take("OK");
                check(find(annotated, draft.id()).notes().get(0).author().equals("editor"), "note broadcast and author");
                check(find(CatalogFile.load(data), draft.id()).notes().get(0).text().contains("第二行"), "notes on disk");
                try (Peer newcomer = new Peer(port, "viewer", server.demoPassword(Role.VIEWER))) {
                    check(find(newcomer.link.initialFish(), draft.id()).name().equals("协作更新"), "late joiner snapshot");
                }

                viewer.send(Packet.of("CHAT", "收到共享修改"));
                check(admin.take("CHAT").field(0).equals("viewer"), "chat sender");
                check(editor.take("CHAT").field(2).equals("收到共享修改"), "chat broadcast");
                viewer.take("CHAT");

                long previousVersion = catalog.version();
                Fish added = new Fish("FTEST", 1, "协作新增", "Test fish", "测试科", "礁区", null, "", "", List.of());
                admin.send(fishRequest("ADD", added));
                Fish newFish = find(state(admin), "FTEST");
                state(editor);
                state(viewer);
                admin.take("OK");
                admin.send(Packet.of("REPLACE", Long.toString(previousVersion), CatalogFile.encode(annotated)));
                check(admin.take("ERROR").field(1).contains("目录已有新修改"), "stale replace rejected");
                admin.send(Packet.of("DELETE", newFish.id(), Long.toString(newFish.version())));
                check(state(admin).size() == 10, "delete broadcast");
                state(editor);
                state(viewer);
                admin.take("OK");
                admin.send(Packet.of("REPLACE", Long.toString(catalog.version()), CatalogFile.encode(seed)));
                check(find(state(admin), draft.id()).name().equals(original.name()), "shared recovery broadcast");
                state(editor);
                state(viewer);
                admin.take("OK");
                admin.send(fishRequest("UPDATE", renamed(updated, "恢复前的旧表单")));
                check(admin.take("ERROR").field(1).contains("新修改"), "restore invalidates previous forms");
            }
        }
        Catalog restarted = new Catalog(CatalogFile.load(data), data);
        check(restarted.snapshot().size() == 10 && restarted.snapshot().get(0).name().equals(seed.get(0).name()),
                "restored state survives restart");
    }

    private static Fish renamed(Fish fish, String name) {
        return new Fish(fish.id(), fish.version(), name, fish.scientificName(), fish.family(), fish.habitat(),
                fish.maxLengthCm(), fish.sourceRef(), fish.description(), fish.notes());
    }

    private static Packet fishRequest(String type, Fish fish) {
        return Packet.of(type, CatalogFile.encodeFish(fish).encode());
    }

    private static List<Fish> state(Peer peer) throws Exception {
        return CatalogFile.decode(peer.take("STATE").field(1));
    }

    private static Fish find(List<Fish> fish, String id) {
        return fish.stream().filter(entry -> entry.id().equals(id)).findFirst().orElseThrow();
    }

    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }

    private static void expectIo(IoAction action) throws IOException {
        try {
            action.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Expected IOException");
    }

    private interface IoAction {
        void run() throws IOException;
    }

    private static final class Peer implements AutoCloseable {
        private final BlockingQueue<Packet> messages = new LinkedBlockingQueue<>();
        private final ClientConnection link;

        private Peer(int port, String username, String password) throws IOException {
            link = ClientConnection.connect("127.0.0.1", port, username, password);
            link.start(messages::add, () -> messages.add(Packet.of("DISCONNECTED")));
        }

        private void send(Packet packet) throws IOException {
            link.send(packet);
        }

        private Packet take(String type) throws InterruptedException {
            Packet packet = messages.poll(7, TimeUnit.SECONDS);
            check(packet != null && packet.type().equals(type), "expected " + type + ", got "
                    + (packet == null ? "timeout" : packet.type()));
            return packet;
        }

        @Override
        public void close() {
            link.close();
        }
    }
}
