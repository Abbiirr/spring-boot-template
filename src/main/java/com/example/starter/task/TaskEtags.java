package com.example.starter.task;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TaskEtags {
    private static final Pattern TAG = Pattern.compile("(?:W/)?\"[!#-~]*\"");

    private TaskEtags() {}

    static String of(long version) {
        return "\"" + version + "\"";
    }

    static boolean matches(String header, long version) {
        if (header == null) return true;
        String value = header.trim();
        if (value.equals("*")) return true;
        boolean matched = false;
        int offset = 0;
        while (offset < value.length()) {
            Matcher matcher = TAG.matcher(value);
            matcher.region(offset, value.length());
            if (!matcher.lookingAt()) throw invalid();
            if (matcher.group().equals(of(version))) matched = true;
            offset = matcher.end();
            while (offset < value.length() && Character.isWhitespace(value.charAt(offset))) offset++;
            if (offset == value.length()) return matched;
            if (value.charAt(offset++) != ',') throw invalid();
            while (offset < value.length() && Character.isWhitespace(value.charAt(offset))) offset++;
            if (offset == value.length()) throw invalid();
        }
        throw invalid();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid If-Match header");
    }
}
