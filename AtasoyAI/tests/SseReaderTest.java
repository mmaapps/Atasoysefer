package com.atasoyyazilim.ai;
import java.io.*;
import java.util.Objects;
public final class SseReaderTest {
    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    public static void main(String[] args) throws Exception {
        SseReader s = new SseReader(new BufferedReader(new StringReader(": ping\r\n\r\ndata: {\"choices\":[]}\r\n\r\ndata: {\"a\":\r\ndata: 1}\r\n\r\ndata: [DONE]\r\n\r\n")));
        check("{\"choices\":[]}", s.next());check("{\"a\":\n1}", s.next());check("[DONE]", s.next());check(null, s.next());
        s = new SseReader(new BufferedReader(new StringReader("event: message\ndata:son")));
        check("son", s.next());check(null,s.next());
        System.out.println("PASS: 6 SSE assertions");
    }
}
