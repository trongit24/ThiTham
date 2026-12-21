package vn.thitham;

import java.util.*;
import java.util.prefs.Preferences;
import static java.nio.charset.StandardCharsets.UTF_8;

// Danh bạ cục bộ theo tên của mình. Chỉ lưu tên và IP, không lưu mã mời.
final class Contacts {
    record Entry(String name, String ip, boolean blocked) {
        boolean matches(Discovery.User u) { return name.equals(u.name()) && ip.equals(u.ip()); }
    }
    private final Preferences store;
    Contacts(String me) {
        store = Preferences.userNodeForPackage(Contacts.class).node("book-" + key(me));
    }

    private static String key(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(UTF_8)).toString();
    }

    void save(String name, String ip, boolean blocked) {
        store.put(key(name + "\n" + ip), name + "\n" + ip + "\n" + blocked);
    }
    void remove(Entry person) { store.remove(key(person.name + "\n" + person.ip)); }
    boolean saved(String name, String ip) {
        return store.get(key(name + "\n" + ip), "").endsWith("\nfalse");
    }
    boolean blocked(String name, String ip) {
        return store.get(key(name + "\n" + ip), "").endsWith("\ntrue");
    }
    List<Entry> all() throws Exception {
        List<Entry> list = new ArrayList<>();
        for (String id : store.keys()) {
            String[] values = store.get(id, "").split("\n");
            if (values.length == 3)
                list.add(new Entry(values[0], values[1], Boolean.parseBoolean(values[2])));
        }
        list.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }
}
