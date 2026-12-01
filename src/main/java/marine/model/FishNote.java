package marine.model;

import java.time.Instant;
import java.util.Objects;

/** 持久化的鱼类批注，作者和时间由服务器在接收时确定。 */
public final class FishNote {
    private final String author;
    private final Instant time;
    private final String text;

    public FishNote(String author, Instant time, String text) {
        this.author = Fish.requiredText(author, "批注作者", 32);
        this.time = Objects.requireNonNull(time);
        this.text = Fish.requiredText(text, "批注", 500);
    }

    public String author() { return author; }
    public Instant time() { return time; }
    public String text() { return text; }
}
