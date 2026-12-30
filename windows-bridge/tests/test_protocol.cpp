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

    // 6. Smart A4 printer resolution: skip Fax/XPS/Thermal sinks & match USB "(Copy 1)" / "(نسخة 1)" names
    std::vector<std::string> winPrinters = {
        "Fax",
        "Microsoft XPS Document Writer",
        "Xprinter XP-365B",
        "HP LaserJet Professional P1102 (Copy 1)"
    };
    assert(isVirtualA4Sink("Fax"));
    assert(isVirtualA4Sink("Microsoft XPS Document Writer"));
    assert(isThermalLabelPrinter("Xprinter XP-365B"));
    assert(!isVirtualA4Sink("HP LaserJet Professional P1102 (Copy 1)"));
    // Even if Windows Default or stale Android setting points to "Fax" or "Xprinter", choose the real A4 laser printer
    assert(selectBestA4Printer("", "Fax", "Microsoft XPS Document Writer", winPrinters) == "HP LaserJet Professional P1102 (Copy 1)");
    assert(selectBestA4Printer("Fax", "", "Fax", winPrinters) == "HP LaserJet Professional P1102 (Copy 1)");
    // Fuzzy match stale USB printer name without "(Copy 1)" suffix
    assert(selectBestA4Printer("HP LaserJet Professional P1102", "", "", winPrinters) == "HP LaserJet Professional P1102 (Copy 1)");

    std::vector<std::string> arCopyPrinters = {
        "Fax",
        "Canon LBP2900 (نسخة 2)"
    };
    assert(selectBestA4Printer("Canon LBP2900", "", "Fax", arCopyPrinters) == "Canon LBP2900 (نسخة 2)");

    // 7. Chunked HTTP body decoding
    std::string chunkedRaw = "7\r\n{\"ok\":t\r\n5;ext=1\r\nrue}\n\r\n0\r\n\r\n";
    std::string decodedChunked;
    assert(decodeChunkedHttpBody(chunkedRaw, decodedChunked));
    assert(decodedChunked == "{\"ok\":true}\n");

    // 8. Data Center SyncHub shop listing, stats & clean reset
    auto shops = hub.listShopCodes();
    bool foundShop1 = false;
    for (const auto& sc : shops) {
        if (sc == "shop1") foundShop1 = true;
    }
    assert(foundShop1);
    auto stats = hub.getShopStats("shop1");
    assert(stats.latestSeq == 2);
    assert(stats.eventCount == 2);
    assert(stats.hasSnapshot);
    assert(stats.snapshotSeq == 2);
    assert(stats.lastActor == "أدمن علي");
    assert(hub.resetShop("shop1"));
    auto statsAfterReset = hub.getShopStats("shop1");
    assert(statsAfterReset.latestSeq == 0 && statsAfterReset.eventCount == 0 && !statsAfterReset.hasSnapshot);

    std::cout << "ALL WINDOWS BRIDGE PROTOCOL & DATA CENTER TESTS PASSED (8/8)!\n";
    return 0;
}
