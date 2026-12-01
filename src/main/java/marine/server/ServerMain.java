package marine.server;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import marine.io.CatalogFile;
import marine.model.Fish;
import marine.service.Catalog;

/** 启动协作服务，加载共享档案并配置 UTF-8 审计日志。 */
public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) {
        try {
            int port = args.length > 0 ? Integer.parseInt(args[0]) : 9070;
            Path folder = Path.of(args.length > 1 ? args[1] : "data/server").toAbsolutePath().normalize();
            InetAddress bindAddress = InetAddress.getByName(args.length > 2 ? args[2] : "127.0.0.1");
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("端口须在 1～65535 之间");
            }
            run(port, folder, bindAddress);
        } catch (IOException | IllegalArgumentException exception) {
            System.err.println("服务器启动或运行失败：" + exception.getMessage());
            System.exit(1);
        }
    }

    private static void run(int port, Path folder, InetAddress bindAddress) throws IOException {
        Files.createDirectories(folder);
        Path data = folder.resolve("catalog.fish");
        try (FileChannel channel = FileChannel.open(folder.resolve("server.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock lock = channel.tryLock()) {
            if (lock == null) {
                throw new IOException("该数据目录已有服务器在使用：" + folder);
            }
            boolean existing = Files.exists(data);
            List<Fish> fish = existing ? CatalogFile.load(data) : CatalogFile.loadSeed();
            if (!existing) {
                CatalogFile.save(data, fish);
            }
            FileHandler handler = new FileHandler(folder.resolve("server.log").toString(), true);
            try {
                Logger log = Logger.getLogger("marine.server");
                log.setUseParentHandlers(false);
                handler.setEncoding("UTF-8");
                handler.setFormatter(new Formatter() {
                    @Override
                    public String format(LogRecord record) {
                        return String.format("%s [%s] %s%n", Instant.ofEpochMilli(record.getMillis()),
                                record.getLevel(), formatMessage(record));
                    }
                });
                log.addHandler(handler);
                try (CollaborationServer server = new CollaborationServer(bindAddress, port, new Catalog(fish, data), log)) {
                    String address = bindAddress.getHostAddress() + ":" + server.port();
                    log.log(Level.INFO, "START address={0} records={1}", new Object[]{address, fish.size()});
                    System.out.println("协作服务器已启动：" + address);
                    System.out.println("数据和日志目录：" + folder);
                    server.printDemoAccounts(System.out);
                    server.serve();
                } finally {
                    log.removeHandler(handler);
                }
            } finally {
                handler.close();
            }
        }
    }
}
