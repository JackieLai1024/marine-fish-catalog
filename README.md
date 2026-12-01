# 海洋鱼类信息管理系统

Java 面向对象程序设计实践课设。桌面端使用 Swing，协作服务使用 TCP Socket，档案使用 UTF-8 文件保存。项目需要 JDK 11 或更高版本，使用 Java 标准库即可编译和运行。

## 启动

在项目目录打开 PowerShell。需要重新编译时，执行以下命令。脚本生成 `build/marine-fish.jar`，这个 JAR 同时包含客户端和服务器。

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

启动客户端，默认进入离线模式并加载随程序打包的 `fish_real.txt`。

```powershell
java -jar .\build\marine-fish.jar
```

如需协作，在另一个终端启动服务器，再开一份客户端。保留服务器终端运行，在两个客户端的「协作 → 连接服务器」中填写 `127.0.0.1` 和端口 `9070`，分别使用管理员和编辑员账号登录。

```powershell
java -cp .\build\marine-fish.jar marine.server.ServerMain
```

| 角色 | 账号 | 共享目录权限 |
| --- | --- | --- |
| 管理员 | `admin` | 查看、导出、聊天、新增、编辑、批注、删除、加载及恢复 |
| 编辑员 | `editor` | 查看、导出、聊天、新增、编辑、批注 |
| 阅览员 | `viewer` | 查看、对比、保存本机副本、导出、聊天 |

服务器每次启动都会生成随机登录口令，并在本机服务器终端显示。重启后请使用新口令。

三种角色都能把当前共享目录另存或备份到本机。共享数据写入 `data/server/catalog.fish`，日志写入 `data/server/server.log`。服务器重启后继续使用上次共享档案。想为答辩启用独立目录时，可用 `java -cp .\build\marine-fish.jar marine.server.ServerMain 9070 data/demo`。

同一局域网内跨电脑演示时，在服务器命令末尾加监听地址 `0.0.0.0`，例如 `marine.server.ServerMain 9070 data/demo 0.0.0.0`。客户端填写服务器电脑的局域网 IP。默认仅监听本机。账号为课程演示配置，TCP 连接使用明文，适用于本机或受信任的教学网络。

## 功能与操作

| 功能 | 操作 |
| --- | --- |
| 加载和保存 | 「文件 → 加载档案」支持原始管道分隔 `.txt` 和系统 `.fish`。编辑后用「保存档案」或「另存为」。 |
| 备份和恢复 | 「备份档案」保存整个目录及批注。「从备份恢复」替换当前目录，确认后才提交。 |
| 增删改查 | 工具栏使用「新增」「编辑」「删除」。关键词输入后即时筛选，可搜索编号、名称、科、栖息环境及描述等字段。 |
| 排序及导出 | 点击表头排序，再次点击切换方向。「导出当前视图」按屏幕上的筛选和排序顺序输出 CSV，清空关键词可以导出全部。 |
| 详情和对比 | 单击表格行查看详情。按住 Ctrl 选两条后点「双鱼对比」，也可以在对比窗里用下拉框选鱼。 |
| 在线修改与批注 | 两个客户端登录同一个服务器后，一端修改会自动同步。选中记录后可在右侧详情页添加批注。 |
| 即时聊天 | 切换到右侧「协作聊天」，输入消息后按 Enter 或点击「发送」。消息广播给当前在线客户端。 |

本地和服务器的档案各自保存。连接服务器时显示共享档案，断开后回到此前的本地目录。本地初次启动显示 10 条鱼，保留了用户文件里的编号、来源和描述。鲸鲨及黄鳍金枪鱼的最大体长在原文件中为空，界面显示“未记录”，CSV 保留空值。

## 答辩演示顺序

1. 离线搜索“鲷科”，点击最大体长表头切换到降序。点击真鲷展示详情，按住 Ctrl 再选黑棘鲷，打开对比并查看体长差。导出 CSV，确认真鲷排在黑棘鲷前面。
2. 清空关键词，新增一条演示记录并编辑，保存及备份。删除后从备份恢复，检查记录是否重新出现。保存和备份会写入完整目录。
3. 两个客户端分别以管理员和编辑员连接服务器。编辑员修改一条记录并添加批注，管理员窗口查看同步结果。任一客户端发一条聊天消息。
4. 在两端同时打开同一条鱼的编辑窗口。先用一端提交，再提交另一端原先打开的表单，展示版本冲突提示。用阅览员登录查看编辑按钮状态，最后打开 `server.log` 展示登录、修改、批注和聊天事件。

## 代码结构与答辩要点

| 阅读入口 | 建议讲解的代码 |
| --- | --- |
| `Fish`、`FishNote`、`Role` | 封装鱼类字段、批注和角色。更新档案时创建新对象，旧表单仍持有打开时的版本。 |
| `Catalog` | 用 `LinkedHashMap` 按编号管理档案。比对版本、验证候选目录，服务器写盘成功后才提交。 |
| `CatalogFile`、`CsvExport` | 原始文本载入、UTF-8 档案序列化、备份恢复和 CSV。写文件时先生成临时文件，再替换目标。 |
| `MainFrame`、`FishTableModel` | Swing 事件监听、行过滤和排序。选中、编辑和导出时将表格视图行号映射到原始数据。 |
| `Packet`、`ClientConnection` | 一条 TCP 消息由长度和内容组成。读写在后台线程进行，界面收到通知后回到 Swing 线程更新。 |
| `ServerMain`、`CollaborationServer` | 用 `ServerSocket` 接收连接，登录及授权由服务器检查。共享修改按顺序提交，写线程负责向各客户端发送。 |

讲多人修改时，可以沿这条路径描述数据流。编辑窗口记录当前档案版本，提交时客户端把旧版本和新字段一起发给服务器。服务器检查账号权限和档案版本。保存成功后广播完整目录，所有客户端刷新表格；旧版本请求会得到冲突提示。完整快照易于实现和演示，适合这个小规模鱼类目录。在线聊天即时广播，批注随档案持久化，日志记录聊天事件而不保存消息正文。

## 验证

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1 -Verify
powershell -ExecutionPolicy Bypass -File .\build.ps1 -VerifyGui
```

`-Verify` 使用临时目录和本机 TCP 回环连接，覆盖文件往返、权限、更新冲突、批注及聊天。`-VerifyGui` 在桌面环境中还会打开 Swing 窗口，检查查询、排序、点击详情、对比及文件菜单操作，并生成 `build/ui-preview.png`。

Java 工程组织参考 [java-development](https://github.com/github/awesome-copilot/tree/main/skills/java-development)，桌面界面组织参考 [javafx-developer](https://github.com/DongZY0617/javafx-skill/tree/main/skills/javafx-developer)，关键类和方法的注释采用 [Google Java Style Guide 的 Javadoc 约定](https://google.github.io/styleguide/javaguide.html#s7-javadoc)。
