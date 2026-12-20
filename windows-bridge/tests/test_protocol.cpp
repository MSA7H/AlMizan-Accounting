#include "../src/bridge_protocol.h"
#include <cassert>
#include <iostream>

int main() {
    using namespace almizan;

    // 1. Base64 binary round-trip (including 0x00 and 0xFF bytes like TSPL BITMAP data)
    std::vector<uint8_t> raw = {0x00, 0x01, 0x7F, 0x80, 0xFE, 0xFF, 'T', 'S', 'P', 'L'};
    std::string enc = base64Encode(raw);
    std::vector<uint8_t> dec = base64Decode(enc);
    assert(dec == raw);

    // 2. JSON extraction with Arabic UTF-8 and escaped characters
    std::string payload = R"({"printer":"Xprinter XP-365B","title":"فاتورة رقم \"INV-0001\"","copies":3,"pagesBase64":["AAAA","BBBB","CCCC"]})";
    assert(extractJsonString(payload, "printer") == "Xprinter XP-365B");
    assert(extractJsonString(payload, "title") == "فاتورة رقم \"INV-0001\"");
    assert(extractJsonInt(payload, "copies", 1) == 3);
    auto pages = extractJsonStringArray(payload, "pagesBase64");
    assert(pages.size() == 3);
    assert(pages[0] == "AAAA" && pages[2] == "CCCC");

    // 3. HTTP header parsing
    std::string hdr = "POST /api/print/tspl-raw HTTP/1.1\r\nHost: 192.168.1.5:9191\r\nX-Bridge-Token: secret123\r\nContent-Length: 4096\r\n\r\n";
    HttpRequest req;
    size_t contentLen = 0;
    assert(parseHttpRequestHeader(hdr, req, contentLen));
    assert(req.method == "POST");
    assert(req.path == "/api/print/tspl-raw");
    assert(req.headers["x-bridge-token"] == "secret123");
    assert(contentLen == 4096);

    // 4. TSPL test label command format
    auto tspl = buildTestTsplLabel(50, 30, 2, "AL-MIZAN", "LAP-101", "950,000 IQD");
    std::string tsplStr(tspl.begin(), tspl.end());
    assert(tsplStr.find("SIZE 50 mm,30 mm\r\n") != std::string::npos);
    assert(tsplStr.find("BARCODE ") != std::string::npos);
    assert(tsplStr.find("PRINT 1,1\r\n") != std::string::npos);

    std::cout << "ALL WINDOWS BRIDGE PROTOCOL TESTS PASSED (4/4)!\n";
    return 0;
}
