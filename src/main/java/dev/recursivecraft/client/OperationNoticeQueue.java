package dev.recursivecraft.client;

/** Feedback lifetime is independent of screen snapshots and GUI rebuilds. */
final class OperationNoticeQueue {
    record Notice(String text, boolean failed) {}
    private Notice active;
    private long expires;

    boolean offer(String text, boolean failed, long now) {
        if (text == null || text.isBlank()) return false;
        Notice next = new Notice(text, failed);
        current(now);
        if (next.equals(active)) return false;
        // Show the newest operation immediately; old feedback must not delay it.
        start(next, now);
        return true;
    }

    Notice current(long now) {
        if (active != null && now >= expires) active = null;
        return active;
    }

    private void start(Notice notice, long now) {
        active = notice;
        expires = now + (notice.failed() ? 4_000 : 2_500);
    }

    void clear() { active = null; expires = 0; }
}
