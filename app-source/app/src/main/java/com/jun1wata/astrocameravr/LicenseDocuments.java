package com.jun1wata.astrocameravr;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

final class LicenseDocuments {
    static final String ROOT = "licenses/";
    static final int PAGE_SIZE = 12_000;
    private static final int MAX_BYTES = 2_000_000;

    record File(String english, String japanese, String path) {}
    record Item(String english, String japanese, List<File> files) {}

    static boolean safePath(String path) {
        return path != null && path.matches("(?:[A-Za-z0-9][A-Za-z0-9_.-]*/)?[A-Za-z0-9][A-Za-z0-9_.-]*");
    }

    static String read(InputStream input) throws IOException {
        try (input) {
            var bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (bytes.size() + count > MAX_BYTES) throw new IOException("License document is too large");
                bytes.write(buffer, 0, count);
            }
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        }
    }

    static List<Item> parse(String index) throws IOException {
        var groups = new LinkedHashMap<String, Item>();
        var paths = new HashSet<String>();
        for (String line : index.split("\\R")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] fields = line.split("\\t", -1);
            if (fields.length != 6 || !fields[0].matches("[a-z][a-z0-9-]*")
                    || fields[1].isBlank() || fields[2].isBlank() || fields[3].isBlank()
                    || fields[4].isBlank() || !safePath(fields[5]) || !paths.add(fields[5])) {
                throw new IOException("Invalid license index");
            }
            Item item = groups.computeIfAbsent(fields[0], key -> new Item(fields[1], fields[2], new ArrayList<>()));
            if (!item.english().equals(fields[1]) || !item.japanese().equals(fields[2])) {
                throw new IOException("Inconsistent license title");
            }
            item.files().add(new File(fields[3], fields[4], fields[5]));
        }
        if (groups.isEmpty()) throw new IOException("Empty license index");
        var items = new ArrayList<Item>();
        for (Item item : groups.values()) {
            items.add(new Item(item.english(), item.japanese(), Collections.unmodifiableList(item.files())));
        }
        return Collections.unmodifiableList(items);
    }

    static List<String> pages(String text) {
        List<String> pages = new ArrayList<>();
        int start = 0;
        while (text.length() - start > PAGE_SIZE) {
            int end = start + PAGE_SIZE;
            int newline = text.lastIndexOf('\n', end - 1);
            if (newline > start + PAGE_SIZE / 2) end = newline + 1;
            else if (Character.isLowSurrogate(text.charAt(end))) end--;
            pages.add(text.substring(start, end));
            start = end;
        }
        pages.add(text.substring(start));
        return pages;
    }
}
