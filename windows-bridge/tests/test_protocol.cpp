#include "../src/bridge_protocol.h"
#include "../src/sync_hub.h"
#include <cassert>
#include <cstdio>
#include <iostream>

int main() {
    using namespace almizan;

    // 1. Base64 binary round-trip (including 0x00 and 0xFF bytes like TSPL BITMAP data)
    std::vector<uint8_t> raw = {0x00, 0x01, 0x7F, 0x80, 0xFE, 0xFF, 'T', 'S', 'P', 'L'};
    std::string enc = base64Encode(raw);
    std::vector<uint8_t> dec = base64Decode(enc);
    assert(dec == raw);

    // 2. JSON extraction with Arabic UTF-8 and escaped characters
    std::string payload = R"({"printer":"Xprinter XP-365B","title":"فاتورة رقم \"INV-0001\"","copies":3,"ts":1766284800000,"pagesBase64":["AAAA","BBBB","CCCC"]})";
    assert(extractJsonString(payload, "printer") == "Xprinter XP-365B");
    assert(extractJsonString(payload, "title") == "فاتورة رقم \"INV-0001\"");
    assert(extractJsonInt(payload, "copies", 1) == 3);
    assert(extractJsonInt64(payload, "ts", 0) == 1766284800000LL);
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

    // 5. Multi-Device SyncHub push, dedupe, pull & snapshot persistence
    std::string testDir = "/tmp/almizan_synchub_test";
    std::remove((testDir + "/shop1_events.tsv").c_str());
    std::remove((testDir + "/shop1_snapshot.json").c_str());
    SyncHub hub(testDir);
    SyncHubEvent ev1{0, "ev-001", "DEV1", "أدمن أحمد", 1766284800001LL, "PRODUCT_UPSERT", "e30="};
    int64_t seq1 = 0;
    bool dup1 = false;
    assert(hub.pushEvent("shop1", ev1, seq1, dup1));
    assert(seq1 == 1 && !dup1);
    // Duplicate push must be idempotent
    int64_t seq1Dup = 0;
    bool dup2 = false;
    assert(hub.pushEvent("shop1", ev1, seq1Dup, dup2));
    assert(seq1Dup == 1 && dup2);
    SyncHubEvent ev2{0, "ev-002", "DEV2", "أدمن علي", 1766284800002LL, "INVOICE_CREATE", "e30="};
    int64_t seq2 = 0;
    bool dup3 = false;
    assert(hub.pushEvent("shop1", ev2, seq2, dup3));
    assert(seq2 == 2 && !dup3);

    int64_t latestSeq = 0;
    auto pulled = hub.pullEvents("shop1", 1, 50, latestSeq);
    assert(latestSeq == 2);
    assert(pulled.size() == 1);
    assert(pulled[0].eventId == "ev-002");
    assert(pulled[0].actor == "أدمن علي");

    int64_t snapSeq = 0;
    assert(hub.saveSnapshot("shop1", "snap-100", "أدمن أحمد", 1766284800010LL, "QkFDS1VQ", snapSeq));
    assert(snapSeq == 2);
    auto snap = hub.loadSnapshot("shop1");
    assert(snap.exists && snap.snapshotId == "snap-100" && snap.snapshotSeq == 2 && snap.backupBase64 == "QkFDS1VQ");

    std::cout << "ALL WINDOWS BRIDGE PROTOCOL & SYNC HUB TESTS PASSED (5/5)!\n";
    return 0;
}
