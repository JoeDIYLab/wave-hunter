// Run on a PC: g++ -std=c++17 -Wall -o t protocol_test.cpp && ./t
#include <iostream>
#include "../scanner/protocol.h"

int failed = 0;
void check(const std::string& got, const std::string& want) {
  if (got == want) return;
  failed++;
  std::cout << "got  " << got << "\nwant " << want << "\n";
}
void checkInt(long got, long want) {
  if (got == want) return;
  failed++;
  std::cout << "got  " << got << "\nwant " << want << "\n";
}
std::string js(const std::string& s) { return jsonString(s.data(), s.size()); }

int main() {
  check(js("LabAP"), "\"LabAP\"");
  check(js("a\"b\\c"), "\"a\\\"b\\\\c\"");
  check(js("x\n{\"type\":\"hello\"}"), "\"x\\u000a{\\\"type\\\":\\\"hello\\\"}\"");
  check(js(std::string("a\0b", 3)), "\"a\\u0000b\"");
  check(js("caf\xC3\xA9"), "\"caf\xC3\xA9\"");
  check(js("\xF0\x9F\x98\x80"), "\"\xF0\x9F\x98\x80\"");
  check(js("bad\xFF"), "\"bad\\ufffd\"");
  check(js("cut\xE2\x82"), "\"cut\\ufffd\\ufffd\"");
  check(js("\xC0\x80"), "\"\\ufffd\\ufffd\"");
  check(js("\xED\xA0\x80"), "\"\\ufffd\\ufffd\\ufffd\"");

  check(parseCommand("{\"cmd\":\"wifi_scan\"}"), "wifi_scan");
  check(parseCommand(" { \"id\":1, \"cmd\" : \"stop\" }\r"), "stop");
  check(parseCommand("  ble_scan \r"), "ble_scan");
  check(parseCommand("{\"cmd\":5}"), "");
  check(parseCommand("{\"cmd\":\"stop"), "");
  check(parseCommand("{\"cmd\""), "");
  check(parseCommand("{}"), "");
  check(parseCommand(" \r"), "");

  checkInt(parseIntField("{\"cmd\":\"wifi_scan\",\"channel\":6}", "channel", 0), 6);
  checkInt(parseIntField(" { \"channel\" : 149 , \"cmd\":\"wifi_scan\"}", "channel", 0), 149);
  checkInt(parseIntField("{\"cmd\":\"wifi_scan\"}", "channel", 0), 0);         // missing -> all
  checkInt(parseIntField("{\"cmd\":\"wifi_scan\",\"channel\":0}", "channel", 7), 0);
  checkInt(parseIntField("{\"channel\":\"6\"}", "channel", 0), 0);            // a string, not a number
  checkInt(parseIntField("wifi_scan", "channel", 0), 0);                       // a bare word has no fields
  checkInt(parseIntField("{\"channel\":-3}", "channel", 0), -3);

  std::cout << (failed ? "FAILED\n" : "all passed\n");
  return failed != 0;
}
