package marine.model;

/** 协作账号的权限层级。界面按角色显示功能，服务器独立检查每次请求。 */
public enum Role {
    ADMIN("管理员"),
    EDITOR("编辑员"),
    VIEWER("阅览员");

    private final String displayName;

    Role(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** 管理员和编辑员可新增、编辑和批注。 */
    public boolean canEdit() {
        return this == ADMIN || this == EDITOR;
    }

    /** 删除和替换整个共享目录只允许管理员执行。 */
    public boolean canManage() {
        return this == ADMIN;
    }
}
