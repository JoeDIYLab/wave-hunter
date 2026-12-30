/*
 * Text handling for the scanner's messages. No Arduino code in here, so it can
 * be tested on a PC (see ../tests/protocol_test.cpp).
 */
#pragma once

#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string>

// Length of the valid UTF-8 character at s, or 0 if the bytes are not valid.
inline size_t utf8Length(const uint8_t* s, size_t left) {
  uint8_t c = s[0];
  size_t need = 0;
  if (c < 0x80) return 1;
  else if (c >= 0xC2 && c <= 0xDF) need = 2;
  else if (c >= 0xE0 && c <= 0xEF) need = 3;
  else if (c >= 0xF0 && c <= 0xF4) need = 4;
  else return 0;
  if (left < need) return 0;
  for (size_t i = 1; i < need; i++) {
    if ((s[i] & 0xC0) != 0x80) return 0;
  }
  if (c == 0xE0 && s[1] < 0xA0) return 0;   // longer than it needs to be
  if (c == 0xED && s[1] > 0x9F) return 0;   // half of a surrogate pair
  if (c == 0xF0 && s[1] < 0x90) return 0;   // longer than it needs to be
  if (c == 0xF4 && s[1] > 0x8F) return 0;   // past the end of Unicode
  return need;
}

// Turns any bytes into a quoted JSON string. Network and device names come from
// strangers and can hold quotes, line breaks or junk, so every name goes
// through here. Bytes that are not text become the Unicode "unknown" mark.
inline std::string jsonString(const char* text, size_t len) {
  const uint8_t* s = reinterpret_cast<const uint8_t*>(text);
  std::string out = "\"";
  for (size_t i = 0; i < len;) {
    size_t n = utf8Length(s + i, len - i);
    if (n == 0) {
      out += "\\ufffd";
      i++;
    } else if (n > 1) {
      out.append(text + i, n);
      i += n;
    } else {
      char c = text[i++];
      if (c == '"' || c == '\\') {
        out += '\\';
        out += c;
      } else if (static_cast<uint8_t>(c) < 0x20 || c == 0x7F) {
        char code[8];
        snprintf(code, sizeof(code), "\\u%04x", c);
        out += code;
      } else {
        out += c;
      }
    }
  }
  return out + "\"";
}

// Reads a whole-number field out of a JSON line, e.g. parseIntField(line,
// "channel"). Returns fallback when the field is missing or not a number.
// Only looks at {...} lines; a bare typed word has no fields.
inline long parseIntField(const std::string& line, const char* key, long fallback) {
  const char* blank = " \t\r\n";
  size_t start = line.find_first_not_of(blank);
  if (start == std::string::npos || line[start] != '{') return fallback;

  std::string needle = std::string("\"") + key + "\"";
  size_t p = line.find(needle, start);
  if (p == std::string::npos) return fallback;
  p = line.find_first_not_of(blank, p + needle.size());
  if (p == std::string::npos || line[p] != ':') return fallback;
  p = line.find_first_not_of(blank, p + 1);
  if (p == std::string::npos) return fallback;

  bool negative = line[p] == '-';
  if (negative) p++;
  if (p >= line.size() || line[p] < '0' || line[p] > '9') return fallback;
  long value = 0;
  while (p < line.size() && line[p] >= '0' && line[p] <= '9') {
    value = value * 10 + (line[p] - '0');
    p++;
  }
  return negative ? -value : value;
}

// Gets the command out of a line. Accepts what the app sends,
// {"cmd":"wifi_scan"}, and the bare word wifi_scan for typing by hand.
// Returns an empty string if there is no command in the line.
inline std::string parseCommand(const std::string& line) {
  const char* blank = " \t\r\n";
  size_t start = line.find_first_not_of(blank);
  if (start == std::string::npos) return "";

  if (line[start] != '{') {
    size_t end = line.find_last_not_of(blank);
    return line.substr(start, end - start + 1);
  }

  size_t p = line.find("\"cmd\"", start);
  if (p == std::string::npos) return "";
  p = line.find_first_not_of(blank, p + 5);
  if (p == std::string::npos || line[p] != ':') return "";
  p = line.find_first_not_of(blank, p + 1);
  if (p == std::string::npos || line[p] != '"') return "";
  size_t end = line.find('"', p + 1);
  if (end == std::string::npos) return "";
  return line.substr(p + 1, end - p - 1);
}
