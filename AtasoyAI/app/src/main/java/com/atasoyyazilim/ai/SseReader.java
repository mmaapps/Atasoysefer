package com.atasoyyazilim.ai;
import java.io.BufferedReader;
import java.io.IOException;
final class SseReader {
    private final BufferedReader input;
    SseReader(BufferedReader input) { this.input = input; }
    String next() throws IOException {
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = input.readLine()) != null) {
            if (line.isEmpty()) {
                if (data.length() != 0) return data.substring(0, data.length() - 1);
                continue;
            }
            if (line.equals("data") || line.startsWith("data:")) {
                String value = line.equals("data") ? "" : line.substring(5);
                if (value.startsWith(" ")) value = value.substring(1);
                data.append(value).append('\n');
            }
        }
        return data.length() == 0 ? null : data.substring(0, data.length() - 1);
    }
}
