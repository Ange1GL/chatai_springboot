package github.angellarios.chatbotai.util;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Runs tasks one after another per key: the conversation uses it so two messages from the same customer are never handled at
 * the same time, while different customers run in parallel. In memory, so it covers one instance; with several instances
 * a database lock would be needed.
 */
public final class KeyedLock<K> {

    private static final class Entry {
        final ReentrantLock lock = new ReentrantLock(true); // fair: messages are handled in the order they arrived
        int users;
    }

    private final Map<K, Entry> entries = new HashMap<>();

    public <T> T run(K key, Supplier<T> task) {
        Entry entry;
        synchronized (entries) {
            entry = entries.computeIfAbsent(key, k -> new Entry());
            entry.users++;
        }
        entry.lock.lock();
        try {
            return task.get();
        } finally {
            entry.lock.unlock();
            synchronized (entries) {
                if (--entry.users == 0) {
                    entries.remove(key);
                }
            }
        }
    }

    public void run(K key, Runnable task) {
        run(key, () -> {
            task.run();
            return null;
        });
    }

    /** Keys currently held or waited for (so tests can check nothing leaks). */
    public int activeKeys() {
        synchronized (entries) {
            return entries.size();
        }
    }
}
