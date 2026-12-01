package marine.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import marine.client.ClientConnection;
import marine.io.CatalogFile;
import marine.io.CsvExport;
import marine.io.Packet;
import marine.model.Fish;
import marine.service.Catalog;

/** 主窗口控制器。所有界面状态在 Swing 事件分派线程中更新。 */
final class MainFrame extends JFrame {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter BACKUP_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter CHAT_TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final Catalog local;
    private Path localPath;
    private boolean dirty;
    private ClientConnection connection;
    private boolean connecting;
    private long remoteVersion;
    private List<Fish> remoteFish = List.of();
    private String pending;

    private final FishTableModel model = new FishTableModel();
    private final JTable table = new JTable(model);
    private final TableRowSorter<FishTableModel> sorter = new TableRowSorter<>(model);
    private final JTextField search = new JTextField(19);
    private final JLabel status = new JLabel("就绪");
    private final JLabel count = new JLabel();
    private final JLabel mode = new JLabel("离线模式");
    private final JLabel source = new JLabel();
    private final JTabbedPane tabs = new JTabbedPane();
    private final FishDetailsPanel details = new FishDetailsPanel(this::addNote);
    private final JTextArea chat = FishDialogs.textArea("", 12, 24, false);
    private final JTextField chatInput = new JTextField();
    private final JButton chatSend = new JButton("发送");
    private final Deque<String> chatHistory = new ArrayDeque<>();

    private final Action add = action("新增", () -> edit(null));
    private final Action edit = action("编辑", () -> edit(selectedFish()));
    private final Action delete = action("删除", this::delete);
    private final Action compare = action("双鱼对比", this::compare);
    private final Action load = action("加载档案…", () -> load(false));
    private final Action save = action("保存档案", () -> save(false));
    private final Action restore = action("从备份恢复…", () -> load(true));
    private final Action login = action("连接服务器…", this::connect);
    private final Action logout = action("断开连接", () -> leaveServer("已断开连接，返回本地档案"));

    MainFrame(List<Fish> initial) {
        super("海洋鱼类信息管理系统");
        local = new Catalog(initial, null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                exit();
            }
        });
        setJMenuBar(createMenu());
        configureTable();
        JPanel work = new JPanel(new BorderLayout(0, 9));
        work.setBorder(BorderFactory.createEmptyBorder(10, 11, 10, 11));
        work.add(createToolbar(), BorderLayout.NORTH);
        tabs.addTab("鱼类详情", details);
        tabs.addTab("协作聊天", createChatPanel());
        tabs.addChangeListener(event -> {
            if (tabs.getSelectedIndex() == 1) {
                tabs.setTitleAt(1, "协作聊天");
            }
        });
        tabs.setMinimumSize(new Dimension(270, 280));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), tabs);
        split.setDividerSize(7);
        split.setResizeWeight(0.68);
        split.setBorder(null);
        work.add(split, BorderLayout.CENTER);
        add(createHeader(), BorderLayout.NORTH);
        add(work, BorderLayout.CENTER);
        add(createStatusBar(), BorderLayout.SOUTH);
        setSize(1170, 700);
        setMinimumSize(new Dimension(910, 545));
        setLocationRelativeTo(null);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(0.68));
        refreshRows();
        selectFirstRow();
        updateMode();
        status.setText("已加载随程序提供的 fish_real.txt");
    }

    private JMenuBar createMenu() {
        JMenuBar menus = new JMenuBar();
        JMenu files = new JMenu("文件");
        addMenu(files, load, KeyEvent.VK_O);
        addMenu(files, save, KeyEvent.VK_S);
        files.add(action("另存为…", () -> save(true)));
        files.addSeparator();
        files.add(action("备份档案…", this::backup));
        files.add(restore);
        files.addSeparator();
        files.add(action("导出当前视图 (CSV)…", this::export));
        files.addSeparator();
        files.add(action("退出", this::exit));
        JMenu records = new JMenu("档案");
        addMenu(records, add, KeyEvent.VK_N);
        records.add(edit);
        records.add(delete);
        records.add(compare);
        addMenu(records, action("查找", () -> search.requestFocusInWindow()), KeyEvent.VK_F);
        JMenu collaboration = new JMenu("协作");
        collaboration.add(login);
        collaboration.add(logout);
        menus.add(files);
        menus.add(records);
        menus.add(collaboration);
        return menus;
    }

    private static void addMenu(JMenu menu, Action action, int key) {
        JMenuItem item = menu.add(action);
        item.setAccelerator(KeyStroke.getKeyStroke(key, KeyEvent.CTRL_DOWN_MASK));
    }

    private JPanel createHeader() {
        JPanel panel = new JPanel(new BorderLayout(12, 5));
        panel.setBackground(new Color(28, 60, 75));
        panel.setBorder(BorderFactory.createEmptyBorder(13, 17, 12, 17));
        JLabel title = new JLabel("海洋鱼类信息管理系统");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 23f));
        title.setForeground(Color.WHITE);
        source.setForeground(new Color(205, 222, 230));
        mode.setForeground(Color.WHITE);
        panel.add(title, BorderLayout.WEST);
        panel.add(source, BorderLayout.SOUTH);
        panel.add(mode, BorderLayout.EAST);
        return panel;
    }

    private JPanel createToolbar() {
        JPanel bar = new JPanel(new BorderLayout(10, 0));
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        JLabel label = new JLabel("关键词");
        label.setLabelFor(search);
        search.setToolTipText("可搜索编号、鱼名、科名、栖息环境、体长、来源和描述");
        JButton clear = new JButton("清空");
        clear.addActionListener(event -> search.setText(""));
        filters.add(label);
        filters.add(search);
        filters.add(clear);
        JPanel commands = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        commands.add(new JButton(add));
        commands.add(new JButton(edit));
        commands.add(new JButton(delete));
        commands.add(new JButton(compare));
        commands.add(new JButton(login));
        bar.add(filters, BorderLayout.WEST);
        bar.add(commands, BorderLayout.EAST);
        return bar;
    }

    private JPanel createStatusBar() {
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0,
                new Color(208, 217, 221)), BorderFactory.createEmptyBorder(5, 12, 5, 12)));
        count.setHorizontalAlignment(JLabel.RIGHT);
        count.setPreferredSize(new Dimension(156, count.getPreferredSize().height));
        bar.add(status, BorderLayout.CENTER);
        bar.add(count, BorderLayout.EAST);
        return bar;
    }

    private JPanel createChatPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JPanel composer = new JPanel(new BorderLayout(6, 0));
        composer.add(chatInput, BorderLayout.CENTER);
        composer.add(chatSend, BorderLayout.EAST);
        chatInput.addActionListener(event -> sendChat());
        chatSend.addActionListener(event -> sendChat());
        panel.add(new JScrollPane(chat), BorderLayout.CENTER);
        panel.add(composer, BorderLayout.SOUTH);
        return panel;
    }

    private void configureTable() {
        table.setRowSorter(sorter);
        Collator chinese = Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        for (int column : new int[]{1, 3, 4}) {
            sorter.setComparator(column, chinese);
        }
        table.setRowHeight(30);
        table.setFillsViewportHeight(true);
        table.setShowGrid(false);
        table.setShowHorizontalLines(true);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setGridColor(new Color(231, 235, 238));
        table.setSelectionBackground(new Color(217, 233, 241));
        table.setSelectionForeground(new Color(25, 55, 72));
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setToolTipText("点击表头切换排序");
        int[] widths = {88, 116, 176, 91, 91, 110};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.setDefaultRenderer(Double.class, new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setHorizontalAlignment(RIGHT);
                setText(value == null ? "未记录   " : FishDialogs.lengthText((Double) value) + "   ");
            }
        });
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateControls();
            }
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { filter(); }
            public void removeUpdate(DocumentEvent event) { filter(); }
            public void changedUpdate(DocumentEvent event) { filter(); }
        });
    }

    private void filter() {
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        String[] terms = query.split("\\s+");
        sorter.setRowFilter(query.isEmpty() ? null : new RowFilter<FishTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends FishTableModel, ? extends Integer> row) {
                return row.getModel().matches(row.getIdentifier(), terms);
            }
        });
        updateControls();
    }

    /** 表格排序后，选中项和导出内容均使用视图行号到模型行号的映射。 */
    private Fish fishAt(int viewRow) {
        return model.row(table.convertRowIndexToModel(viewRow));
    }

    private Fish selectedFish() {
        return table.getSelectedRow() < 0 ? null : fishAt(table.getSelectedRow());
    }

    private List<Fish> currentFish() {
        return connection == null ? local.snapshot() : remoteFish;
    }

    private void refreshRows() {
        Set<String> selected = new HashSet<>();
        for (int viewRow : table.getSelectedRows()) {
            selected.add(fishAt(viewRow).id());
        }
        table.clearSelection();
        model.setEntries(currentFish());
        for (int viewRow = 0; viewRow < table.getRowCount(); viewRow++) {
            if (selected.contains(fishAt(viewRow).id())) {
                table.addRowSelectionInterval(viewRow, viewRow);
            }
        }
        updateControls();
    }

    private void selectFirstRow() {
        if (table.getRowCount() > 0) {
            table.setRowSelectionInterval(0, 0);
        }
    }

    private void updateControls() {
        boolean offline = connection == null;
        boolean ready = pending == null;
        boolean canEdit = ready && (offline || connection.role().canEdit());
        boolean canManage = ready && (offline || connection.role().canManage());
        boolean single = table.getSelectedRowCount() == 1;
        add.setEnabled(canEdit);
        edit.setEnabled(canEdit && single);
        delete.setEnabled(canManage && single);
        compare.setEnabled(model.getRowCount() >= 2);
        load.setEnabled(canManage);
        restore.setEnabled(canManage);
        login.setEnabled(offline && !connecting);
        logout.setEnabled(!offline);
        chatInput.setEnabled(!offline);
        chatSend.setEnabled(!offline);
        details.display(selectedFish(), !offline && single && canEdit);
        count.setText("显示 " + table.getRowCount() + " / " + model.getRowCount() + " 条");
    }

    private void updateMode() {
        if (connection == null) {
            mode.setText(connecting ? "正在连接…" : "离线模式");
            String filename = localPath == null ? "本地档案" : localPath.getFileName().toString();
            source.setText(filename + (dirty ? "  ·  有未保存修改" : ""));
            chat.setText("从「协作」菜单连接服务器后可聊天。");
        } else {
            source.setText("服务器共享档案 · 修改自动保存");
        }
        updateControls();
    }

    private void edit(Fish original) {
        ClientConnection openedOn = connection;
        Fish draft = FishDialogs.edit(this, original);
        if (draft == null || !sameSession(openedOn)) {
            return;
        }
        boolean creating = original == null;
        try {
            if (openedOn != null) {
                submit(Packet.of(creating ? "ADD" : "UPDATE", CatalogFile.encodeFish(draft).encode()));
            } else {
                if (creating) {
                    local.add(draft);
                } else {
                    local.update(draft);
                }
                localChanged(creating ? "已新增档案" : "已更新档案");
                selectById(draft.id());
            }
        } catch (IOException | IllegalArgumentException exception) {
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private void selectById(String id) {
        for (int row = 0; row < table.getRowCount(); row++) {
            if (fishAt(row).id().equals(id)) {
                table.setRowSelectionInterval(row, row);
                table.scrollRectToVisible(table.getCellRect(row, 0, true));
                return;
            }
        }
    }

    private void delete() {
        Fish fish = selectedFish();
        ClientConnection openedOn = connection;
        if (fish == null || !confirm("确定删除「" + fish.name() + "」及其批注？", "删除档案")
                || !sameSession(openedOn)) {
            return;
        }
        try {
            if (openedOn != null) {
                submit(Packet.of("DELETE", fish.id(), Long.toString(fish.version())));
            } else {
                local.delete(fish.id(), fish.version());
                localChanged("已删除档案");
            }
        } catch (IOException | IllegalArgumentException exception) {
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private void addNote() {
        Fish fish = selectedFish();
        ClientConnection openedOn = connection;
        if (fish == null || openedOn == null) {
            return;
        }
        String note = FishDialogs.note(this, fish);
        if (note != null && sameSession(openedOn)) {
            submit(Packet.of("NOTE", fish.id(), note));
        }
    }

    private void compare() {
        List<Fish> selected = new ArrayList<>();
        for (int row : table.getSelectedRows()) {
            selected.add(fishAt(row));
        }
        FishDialogs.compare(this, currentFish(), selected);
    }

    private void localChanged(String message) {
        dirty = true;
        refreshRows();
        updateMode();
        status.setText(message);
    }

    private void load(boolean backup) {
        ClientConnection openedOn = connection;
        long version = openedOn == null ? local.version() : remoteVersion;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(backup ? "选择要恢复的备份" : "加载鱼类档案");
        chooser.setFileFilter(new FileNameExtensionFilter("鱼类档案 (*.fish, *.txt)", "fish", "txt"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION || !sameSession(openedOn)) {
            return;
        }
        Path chosen = chooser.getSelectedFile().toPath();
        if (openedOn == null && ((backup && !confirm("恢复备份会替换当前本地目录。确定恢复？", "恢复备份"))
                || !confirmLocalChanges() || !sameSession(null))) {
            return;
        }
        try {
            List<Fish> loaded = CatalogFile.load(chosen);
            if (openedOn != null) {
                if (confirm("用选中文件的 " + loaded.size() + " 条数据替换服务器共享档案？", "确认替换共享档案")
                        && sameSession(openedOn)) {
                    submit(Packet.of("REPLACE", Long.toString(version), CatalogFile.encode(loaded)));
                }
                return;
            }
            local.replace(loaded, version);
            boolean nativeFile = chosen.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".fish");
            localPath = backup || !nativeFile ? null : chosen;
            dirty = backup;
            resetRows();
            status.setText((backup ? "已恢复备份  " : "已加载档案  ") + chosen.getFileName());
        } catch (IOException | IllegalArgumentException exception) {
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private boolean save(boolean chooseNewPath) {
        ClientConnection openedOn = connection;
        Path target = openedOn == null && !chooseNewPath ? localPath : null;
        if (target == null) {
            target = chooseOutput("保存档案", "catalog.fish", "fish");
        }
        if (target == null || !sameSession(openedOn)) {
            return false;
        }
        try {
            CatalogFile.save(target, currentFish());
            if (openedOn == null) {
                localPath = target;
                dirty = false;
                updateMode();
            }
            status.setText("已保存到  " + target.getFileName());
            return true;
        } catch (IOException exception) {
            FishDialogs.showError(this, "保存失败：" + exception.getMessage());
            return false;
        }
    }

    private void backup() {
        List<Fish> snapshot = currentFish();
        Path target = chooseOutput("备份整个目录", "backup-" + BACKUP_TIME.format(LocalDateTime.now()) + ".fish", "fish");
        if (target != null) {
            try {
                CatalogFile.save(target, snapshot);
                status.setText("已备份 " + snapshot.size() + " 条档案到  " + target.getFileName());
            } catch (IOException exception) {
                FishDialogs.showError(this, "备份失败：" + exception.getMessage());
            }
        }
    }

    private void export() {
        List<Fish> visible = new ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            visible.add(fishAt(row));
        }
        Path target = chooseOutput("导出当前筛选及排序结果", "fish-results.csv", "csv");
        if (target != null) {
            try {
                CsvExport.save(target, visible);
                status.setText("已导出 " + visible.size() + " 条记录到  " + target.getFileName());
            } catch (IOException exception) {
                FishDialogs.showError(this, "导出失败：" + exception.getMessage());
            }
        }
    }

    private Path chooseOutput(String title, String filename, String extension) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("*." + extension, extension));
        chooser.setSelectedFile(new java.io.File(filename));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        Path path = chooser.getSelectedFile().toPath();
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + extension)) {
            path = path.resolveSibling(path.getFileName() + "." + extension);
        }
        return !Files.exists(path) || confirm("覆盖已有文件「" + path.getFileName() + "」？", "确认覆盖") ? path : null;
    }

    private boolean confirmLocalChanges() {
        if (!dirty) {
            return true;
        }
        Object[] options = {"保存", "放弃修改", "取消"};
        int choice = JOptionPane.showOptionDialog(this, "本地档案有未保存修改。", "处理本地修改",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
        if (choice == 0 && connection != null) {
            return saveLocalWhileConnected();
        }
        return choice == 1 || (choice == 0 && save(false));
    }

    private boolean saveLocalWhileConnected() {
        Path chosen = localPath == null ? chooseOutput("保存本地档案", "catalog.fish", "fish") : localPath;
        if (chosen == null) {
            return false;
        }
        try {
            CatalogFile.save(chosen, local.snapshot());
            localPath = chosen;
            dirty = false;
            return true;
        } catch (IOException exception) {
            FishDialogs.showError(this, exception.getMessage());
            return false;
        }
    }

    private void connect() {
        JTextField host = new JTextField("127.0.0.1", 18);
        JTextField port = new JTextField("9070");
        JTextField username = new JTextField();
        JPasswordField password = new JPasswordField();
        JPanel form = new JPanel(new GridBagLayout());
        FishDialogs.addField(form, 0, "服务器", host);
        FishDialogs.addField(form, 1, "端口", port);
        FishDialogs.addField(form, 2, "账号", username);
        FishDialogs.addField(form, 3, "密码", password);
        while (JOptionPane.showConfirmDialog(this, form, "连接协作服务器", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                int number = Integer.parseInt(port.getText().strip());
                if (host.getText().isBlank() || username.getText().isBlank() || number < 1 || number > 65535) {
                    throw new IllegalArgumentException("请填写服务器、账号以及 1～65535 之间的端口。");
                }
                char[] secret = password.getPassword();
                startConnection(host.getText().strip(), number, username.getText().strip(), new String(secret));
                Arrays.fill(secret, '\0');
                password.setText("");
                return;
            } catch (NumberFormatException exception) {
                FishDialogs.showError(this, "端口必须是整数。");
            } catch (IllegalArgumentException exception) {
                FishDialogs.showError(this, exception.getMessage());
            }
        }
    }

    private void startConnection(String host, int port, String user, String password) {
        connecting = true;
        updateMode();
        new SwingWorker<ClientConnection, Void>() {
            @Override
            protected ClientConnection doInBackground() throws IOException {
                return ClientConnection.connect(host, port, user, password);
            }

            @Override
            protected void done() {
                connecting = false;
                try {
                    ClientConnection opened = get();
                    if (!isDisplayable()) {
                        opened.close();
                        return;
                    }
                    connection = opened;
                    remoteFish = opened.initialFish();
                    remoteVersion = opened.initialVersion();
                    mode.setText(user + " · " + opened.role().displayName());
                    chatHistory.clear();
                    chat.setText("已连接 " + host + ":" + port + "。\n");
                    tabs.setTitleAt(1, "协作聊天");
                    resetRows();
                    status.setText("已连接服务器  " + host + ":" + port);
                    opened.start(packet -> SwingUtilities.invokeLater(() -> receive(opened, packet)),
                            () -> SwingUtilities.invokeLater(() -> {
                                if (connection == opened) {
                                    leaveServer("与服务器的连接已中断，已返回本地档案");
                                }
                            }));
                } catch (ExecutionException exception) {
                    updateMode();
                    if (isDisplayable()) {
                        FishDialogs.showError(MainFrame.this, "连接失败：" + exception.getCause().getMessage());
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    updateMode();
                }
            }
        }.execute();
    }

    private void submit(Packet packet) {
        if (pending != null) {
            FishDialogs.showError(this, "上一项修改正在处理，请稍后重试。");
            return;
        }
        try {
            connection.send(packet);
            pending = packet.type();
            status.setText("等待服务器确认…");
            updateControls();
        } catch (IOException exception) {
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private void receive(ClientConnection opened, Packet packet) {
        if (connection != opened) {
            return;
        }
        try {
            switch (packet.type()) {
                case "STATE":
                    packet.requireFields(2);
                    long version = Long.parseLong(packet.field(0));
                    if (version > remoteVersion) {
                        remoteFish = CatalogFile.decode(packet.field(1));
                        remoteVersion = version;
                        refreshRows();
                        status.setText("共享档案已同步");
                    }
                    break;
                case "OK":
                    packet.requireFields(1);
                    finishRequest(packet.field(0));
                    status.setText("修改已保存并同步");
                    break;
                case "ERROR":
                    packet.requireFields(2);
                    finishRequest(packet.field(0));
                    status.setText("服务器拒绝该操作");
                    FishDialogs.showError(this, packet.field(1));
                    break;
                case "CHAT":
                    packet.requireFields(3);
                    receiveChat(packet);
                    break;
                default:
                    throw new IOException("无法识别的服务器消息");
            }
        } catch (IOException | RuntimeException exception) {
            leaveServer("服务器消息有误，已返回本地档案");
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private void finishRequest(String type) {
        if (type.equals(pending)) {
            pending = null;
            updateControls();
        }
    }

    private void receiveChat(Packet packet) {
        chatHistory.addLast(CHAT_TIME.format(Instant.parse(packet.field(1))) + "  " + packet.field(0)
                + "\n" + packet.field(2));
        if (chatHistory.size() > 100) {
            chatHistory.removeFirst();
        }
        chat.setText(String.join("\n\n", chatHistory));
        chat.setCaretPosition(chat.getDocument().getLength());
        if (tabs.getSelectedIndex() != 1) {
            tabs.setTitleAt(1, "协作聊天（新消息）");
        }
    }

    private void sendChat() {
        if (connection == null) {
            return;
        }
        String text = chatInput.getText().strip();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > 500) {
            FishDialogs.showError(this, "每条聊天消息最多 500 字符。");
            return;
        }
        try {
            connection.send(Packet.of("CHAT", text));
            chatInput.setText("");
        } catch (IOException exception) {
            FishDialogs.showError(this, exception.getMessage());
        }
    }

    private void leaveServer(String message) {
        ClientConnection old = connection;
        connection = null;
        pending = null;
        remoteFish = List.of();
        if (old != null) {
            old.close();
        }
        chatHistory.clear();
        chatInput.setText("");
        tabs.setTitleAt(1, "协作聊天");
        resetRows();
        status.setText(message);
    }

    private void resetRows() {
        search.setText("");
        table.clearSelection();
        refreshRows();
        selectFirstRow();
        updateMode();
    }

    private boolean sameSession(ClientConnection expected) {
        if (connection == expected) {
            return true;
        }
        FishDialogs.showError(this, "协作连接已变化，请在当前档案上重新操作。");
        return false;
    }

    private boolean confirm(String message, String title) {
        return JOptionPane.showConfirmDialog(this, message, title, JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private void exit() {
        if (confirmLocalChanges()) {
            ClientConnection old = connection;
            connection = null;
            if (old != null) {
                old.close();
            }
            dispose();
        }
    }

    private static Action action(String label, Runnable task) {
        return new AbstractAction(label) {
            @Override
            public void actionPerformed(ActionEvent event) {
                task.run();
            }
        };
    }
}
