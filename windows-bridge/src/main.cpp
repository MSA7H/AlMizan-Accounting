#define _WIN32_WINNT 0x0601
#define WIN32_LEAN_AND_MEAN

#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <shellapi.h>
#include <objidl.h>
#include <gdiplus.h>

#include "bridge_protocol.h"
#include "win_printer.h"
#include "sync_hub.h"
#include "web_app_bundle.h"

#include <algorithm>
#include <atomic>
#include <ctime>
#include <deque>
#include <sstream>
#include <string>
#include <vector>

using namespace almizan;

namespace {

constexpr UINT WM_TRAYICON = WM_APP + 101;
constexpr UINT WM_LOG_UPDATED = WM_APP + 102;
constexpr UINT_PTR IDT_AUTO_OPEN_ERP = 3001;

constexpr int ID_TRAY_OPEN_ERP = 2000;
constexpr int ID_TRAY_SHOW = 2001;
constexpr int ID_TRAY_EXIT = 2003;

constexpr int IDC_COMBO_A4 = 101;
constexpr int IDC_COMBO_TSPL = 102;
constexpr int IDC_EDIT_PORT = 103;
constexpr int IDC_EDIT_TOKEN = 104;
constexpr int IDC_CHK_AUTOSTART = 105;
constexpr int IDC_BTN_SAVE = 106;
constexpr int IDC_BTN_REFRESH = 107;
constexpr int IDC_BTN_TEST_A4 = 108;
constexpr int IDC_BTN_TEST_TSPL = 109;
constexpr int IDC_BTN_OPEN_ERP = 110;
constexpr int IDC_EDIT_LOG = 111;
constexpr int IDC_STATIC_ADDR = 112;
constexpr int IDC_CHK_AUTOOPEN = 113;

CRITICAL_SECTION g_lock;
BridgeConfig g_cfg;
SyncHub* g_syncHub = nullptr;
std::deque<std::string> g_logs;
std::atomic<bool> g_running{true};
std::atomic<int> g_jobCount{0};
SOCKET g_httpListenSock = INVALID_SOCKET;
SOCKET g_udpSock = INVALID_SOCKET;
HWND g_mainWnd = nullptr;
NOTIFYICONDATAW g_nid{};
HFONT g_font = nullptr;
HFONT g_fontBold = nullptr;
bool g_reallyExit = false;

struct ClientConnArgs {
    SOCKET sock;
    bool isLocal;
};

std::string currentTimeStr() {
    std::time_t now = std::time(nullptr);
    std::tm tmBuf{};
    localtime_s(&tmBuf, &now);
    char buf[32];
    snprintf(buf, sizeof(buf), "%02d:%02d:%02d", tmBuf.tm_hour, tmBuf.tm_min, tmBuf.tm_sec);
    return buf;
}

void appendLog(const std::string& msg) {
    std::string entry = "[" + currentTimeStr() + "] " + msg;
    EnterCriticalSection(&g_lock);
    g_logs.push_front(entry);
    while (g_logs.size() > 160) g_logs.pop_back();
    LeaveCriticalSection(&g_lock);
    if (g_mainWnd) {
        PostMessageW(g_mainWnd, WM_LOG_UPDATED, 0, 0);
    }
}

bool fileExistsW(const std::wstring& path) {
    DWORD attrs = GetFileAttributesW(path.c_str());
    return attrs != INVALID_FILE_ATTRIBUTES && (attrs & FILE_ATTRIBUTE_DIRECTORY) == 0;
}

std::wstring getEnvW(const wchar_t* name) {
    wchar_t buf[MAX_PATH * 2] = {0};
    DWORD n = GetEnvironmentVariableW(name, buf, MAX_PATH * 2);
    return (n > 0 && n < MAX_PATH * 2) ? std::wstring(buf, n) : L"";
}

/**
 * Launches the integrated Al-Mizan Desktop Accounting ERP window.
 * Prefers Chromium --app= standalone window mode (zero browser tabs/URL bar — true native desktop feel)
 * on Windows 7/8/10/11 when Chrome, Edge, or Brave is installed, and falls back seamlessly to the
 * default Windows browser (e.g. Firefox).
 */
void launchDesktopErpWindow(HWND hwnd) {
    EnterCriticalSection(&g_lock);
    int port = g_cfg.port;
    LeaveCriticalSection(&g_lock);

    std::wstring url = L"http://127.0.0.1:" + std::to_wstring(port) + L"/";
    std::wstring pf = getEnvW(L"ProgramFiles");
    std::wstring pf86 = getEnvW(L"ProgramFiles(x86)");
    std::wstring localApp = getEnvW(L"LOCALAPPDATA");

    std::vector<std::wstring> appBrowsers;
    auto pushIfBase = [&](const std::wstring& base, const wchar_t* rel) {
        if (!base.empty()) appBrowsers.push_back(base + L"\\" + rel);
    };
    pushIfBase(pf, L"Google\\Chrome\\Application\\chrome.exe");
    pushIfBase(pf86, L"Google\\Chrome\\Application\\chrome.exe");
    pushIfBase(localApp, L"Google\\Chrome\\Application\\chrome.exe");
    pushIfBase(pf86, L"Microsoft\\Edge\\Application\\msedge.exe");
    pushIfBase(pf, L"Microsoft\\Edge\\Application\\msedge.exe");
    pushIfBase(pf, L"BraveSoftware\\Brave-Browser\\Application\\brave.exe");
    pushIfBase(pf86, L"BraveSoftware\\Brave-Browser\\Application\\brave.exe");
    pushIfBase(localApp, L"BraveSoftware\\Brave-Browser\\Application\\brave.exe");

    for (const auto& exe : appBrowsers) {
        if (fileExistsW(exe)) {
            std::wstring args = L"--app=" + url + L" --window-size=1280,820";
            HINSTANCE res = ShellExecuteW(hwnd, L"open", exe.c_str(), args.c_str(), nullptr, SW_SHOWNORMAL);
            if (reinterpret_cast<intptr_t>(res) > 32) {
                appendLog("Launched Desktop ERP window (standalone app mode)");
                return;
            }
        }
    }

    ShellExecuteW(hwnd, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
    appendLog("Launched Desktop ERP in default browser -> http://127.0.0.1:" + std::to_string(port) + "/");
}

std::string buildStatusJson(bool includeSecretToken) {
    auto printers = listWindowsPrinters();
    std::string ip = getLocalLanIpUtf8();
    std::string pc = getComputerNameUtf8();

    EnterCriticalSection(&g_lock);
    BridgeConfig cfg = g_cfg;
    std::vector<std::string> logs(g_logs.begin(), g_logs.end());
    LeaveCriticalSection(&g_lock);

    SyncHub::SyncShopStats stats{};
    if (g_syncHub) {
        stats = g_syncHub->getShopStats(cfg.shopCode);
    }

    std::ostringstream oss;
    oss << "{\"ok\":true,\"app\":\"AlMizanDesktopERP\",\"version\":\"1.7.0\",\"desktopErp\":true,\"syncHub\":true,\"os\":\"Windows 7 32-bit\","
        << "\"computerName\":\"" << jsonEscape(pc) << "\","
        << "\"ip\":\"" << jsonEscape(ip) << "\","
        << "\"port\":" << cfg.port << ","
        << "\"shopCode\":\"" << jsonEscape(cfg.shopCode) << "\","
        << "\"autoOpenApp\":" << (cfg.autoOpenApp ? "true" : "false") << ","
        << "\"defaultA4Printer\":\"" << jsonEscape(cfg.defaultA4Printer) << "\","
        << "\"defaultTsplPrinter\":\"" << jsonEscape(cfg.defaultTsplPrinter) << "\","
        << "\"jobCount\":" << g_jobCount.load() << ","
        << "\"syncLatestSeq\":" << stats.latestSeq << ","
        << "\"syncEventCount\":" << stats.eventCount << ","
        << "\"syncHasSnapshot\":" << (stats.hasSnapshot ? "true" : "false") << ",";
    if (includeSecretToken) {
        oss << "\"authToken\":\"" << jsonEscape(cfg.authToken) << "\",";
    }
    oss << "\"printers\":[";
    for (size_t i = 0; i < printers.size(); ++i) {
        if (i > 0) oss << ",";
        oss << "\"" << jsonEscape(printers[i]) << "\"";
    }
    oss << "],\"logs\":[";
    for (size_t i = 0; i < logs.size(); ++i) {
        if (i > 0) oss << ",";
        oss << "\"" << jsonEscape(logs[i]) << "\"";
    }
    oss << "]}";
    return oss.str();
}

bool recvExactOrUntil(SOCKET sock, std::string& buffer, size_t maxBytes) {
    char tmp[65536];
    while (buffer.size() < maxBytes) {
        int r = recv(sock, tmp, static_cast<int>(std::min<size_t>(sizeof(tmp), maxBytes - buffer.size())), 0);
        if (r <= 0) return false;
        buffer.append(tmp, static_cast<size_t>(r));
    }
    return true;
}

bool hasChunkedTerminator(const std::string& s) {
    if (s.size() >= 5 && s.compare(0, 5, "0\r\n\r\n") == 0) return true;
    return s.find("\r\n0\r\n\r\n") != std::string::npos;
}

bool recvChunkedStream(SOCKET sock, std::string& rawChunked, size_t maxBytes) {
    char tmp[65536];
    while (!hasChunkedTerminator(rawChunked)) {
        if (rawChunked.size() > maxBytes) return false;
        int r = recv(sock, tmp, sizeof(tmp), 0);
        if (r <= 0) return false;
        rawChunked.append(tmp, static_cast<size_t>(r));
    }
    return true;
}

void sendAll(SOCKET sock, const std::string& data) {
    size_t sent = 0;
    while (sent < data.size()) {
        int s = send(sock, data.data() + sent, static_cast<int>(data.size() - sent), 0);
        if (s <= 0) break;
        sent += static_cast<size_t>(s);
    }
}

void handleHttpClient(SOCKET client, bool isLocalClient) {
    DWORD timeoutMs = 90000;
    setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, reinterpret_cast<const char*>(&timeoutMs), sizeof(timeoutMs));
    setsockopt(client, SOL_SOCKET, SO_SNDTIMEO, reinterpret_cast<const char*>(&timeoutMs), sizeof(timeoutMs));

    std::string raw;
    char tmp[8192];
    size_t hdrEnd = std::string::npos;
    while (hdrEnd == std::string::npos && raw.size() < 65536) {
        int r = recv(client, tmp, sizeof(tmp), 0);
        if (r <= 0) {
            closesocket(client);
            return;
        }
        raw.append(tmp, static_cast<size_t>(r));
        hdrEnd = raw.find("\r\n\r\n");
    }

    if (hdrEnd == std::string::npos) {
        sendAll(client, buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"Invalid HTTP headers\"}"));
        closesocket(client);
        return;
    }

    HttpRequest req;
    size_t contentLength = 0;
    if (!parseHttpRequestHeader(raw.substr(0, hdrEnd), req, contentLength)) {
        sendAll(client, buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"Malformed HTTP request\"}"));
        closesocket(client);
        return;
    }

    // Strip query string if present for routing
    std::string routePath = req.path;
    size_t qpos = routePath.find('?');
    if (qpos != std::string::npos) routePath = routePath.substr(0, qpos);

    constexpr size_t MAX_BODY_BYTES = 96 * 1024 * 1024;
    if (contentLength > MAX_BODY_BYTES) {
        sendAll(client, buildHttpResponse(413, "Payload Too Large", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"حجم ملف الطباعة كبير جداً\"}"));
        closesocket(client);
        return;
    }

    bool isChunked = false;
    auto teIt = req.headers.find("transfer-encoding");
    if (teIt != req.headers.end()) {
        std::string teLow = teIt->second;
        std::transform(teLow.begin(), teLow.end(), teLow.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
        isChunked = (teLow.find("chunked") != std::string::npos);
    }

    if (isChunked) {
        std::string rawChunked = raw.substr(hdrEnd + 4);
        if (!recvChunkedStream(client, rawChunked, MAX_BODY_BYTES) || !decodeChunkedHttpBody(rawChunked, req.body)) {
            appendLog("HTTP ERROR: Incomplete or malformed chunked transfer for " + routePath);
            sendAll(client, buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"انقطع اتصال الواي فاي قبل اكتمال الإرسال — أعد المحاولة\"}"));
            closesocket(client);
            return;
        }
    } else {
        req.body = raw.substr(hdrEnd + 4);
        if (req.body.size() < contentLength) {
            req.body.reserve(contentLength);
            if (!recvExactOrUntil(client, req.body, contentLength) || req.body.size() < contentLength) {
                appendLog("HTTP ERROR: Incomplete body " + std::to_string(req.body.size()) + "/" + std::to_string(contentLength) + " bytes for " + routePath);
                sendAll(client, buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"انقطع اتصال الواي فاي قبل اكتمال الإرسال — أعد المحاولة\"}"));
                closesocket(client);
                return;
            }
        }
        if (req.body.size() > contentLength) {
            req.body.resize(contentLength);
        }
    }

    if (req.method == "OPTIONS") {
        sendAll(client, buildHttpResponse(204, "No Content", "text/plain", ""));
        closesocket(client);
        return;
    }

    // Serve Embedded Full Desktop ERP Web Assets (100% offline, single EXE)
    if (req.method == "GET") {
        if (routePath == "/" || routePath == "/index.html") {
            sendAll(client, buildHttpResponse(200, "OK", "text/html; charset=utf-8", get_WEB_INDEX_HTML()));
            closesocket(client);
            return;
        }
        if (routePath == "/app.css") {
            sendAll(client, buildHttpResponse(200, "OK", "text/css; charset=utf-8", get_WEB_APP_CSS()));
            closesocket(client);
            return;
        }
        if (routePath == "/erp_engine.js") {
            sendAll(client, buildHttpResponse(200, "OK", "application/javascript; charset=utf-8", get_WEB_ERP_ENGINE_JS()));
            closesocket(client);
            return;
        }
        if (routePath == "/qr_barcode.js") {
            sendAll(client, buildHttpResponse(200, "OK", "application/javascript; charset=utf-8", get_WEB_QR_BARCODE_JS()));
            closesocket(client);
            return;
        }
        if (routePath == "/app_ui.js") {
            sendAll(client, buildHttpResponse(200, "OK", "application/javascript; charset=utf-8", get_WEB_APP_UI_JS()));
            closesocket(client);
            return;
        }
    }

    EnterCriticalSection(&g_lock);
    BridgeConfig cfg = g_cfg;
    LeaveCriticalSection(&g_lock);

    // Enforce optional auth token for remote Wi-Fi clients (localhost PC ERP is always trusted)
    if (!isLocalClient && routePath != "/api/ping" && !cfg.authToken.empty()) {
        auto it = req.headers.find("x-bridge-token");
        std::string provided = (it != req.headers.end()) ? it->second : "";
        if (provided != cfg.authToken) {
            sendAll(client, buildHttpResponse(401, "Unauthorized", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"رمز الحماية (Token) غير صحيح\"}"));
            closesocket(client);
            return;
        }
    }

    std::string response;
    if (req.method == "GET" && (routePath == "/api/status" || routePath == "/api/printers" || routePath == "/api/ping")) {
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", buildStatusJson(isLocalClient));
    } else if (req.method == "POST" && routePath == "/api/config") {
        std::string a4 = extractJsonString(req.body, "defaultA4Printer", cfg.defaultA4Printer);
        std::string tspl = extractJsonString(req.body, "defaultTsplPrinter", cfg.defaultTsplPrinter);
        std::string tok = extractJsonString(req.body, "authToken", cfg.authToken);
        std::string shCode = extractJsonString(req.body, "shopCode", cfg.shopCode);
        int autoOpen = extractJsonInt(req.body, "autoOpenApp", cfg.autoOpenApp ? 1 : 0);
        EnterCriticalSection(&g_lock);
        g_cfg.defaultA4Printer = a4;
        g_cfg.defaultTsplPrinter = tspl;
        g_cfg.authToken = tok;
        if (!shCode.empty()) g_cfg.shopCode = SyncHub::sanitizeShopCode(shCode);
        g_cfg.autoOpenApp = (autoOpen != 0);
        saveBridgeConfig(g_cfg);
        LeaveCriticalSection(&g_lock);
        appendLog("Config updated | A4: " + a4 + " | TSPL: " + tspl);
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"message\":\"تم حفظ إعدادات الطابعات والجسر بنجاح ✓\"}");
    } else if (req.method == "GET" && routePath == "/api/sync/shops" && g_syncHub) {
        auto shops = g_syncHub->listShopCodes();
        auto stats = g_syncHub->getShopStats(cfg.shopCode);
        std::ostringstream oss;
        oss << "{\"ok\":true,\"activeShopCode\":\"" << jsonEscape(cfg.shopCode) << "\",\"shops\":[";
        for (size_t i = 0; i < shops.size(); ++i) {
            if (i > 0) oss << ",";
            oss << "\"" << jsonEscape(shops[i]) << "\"";
        }
        oss << "],\"stats\":{\"latestSeq\":" << stats.latestSeq
            << ",\"eventCount\":" << stats.eventCount
            << ",\"hasSnapshot\":" << (stats.hasSnapshot ? "true" : "false")
            << ",\"snapshotSeq\":" << stats.snapshotSeq
            << ",\"lastActor\":\"" << jsonEscape(stats.lastActor) << "\""
            << ",\"lastTimestampMs\":" << stats.lastTimestampMs << "}}";
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
    } else if (req.method == "POST" && routePath == "/api/sync/shop" && g_syncHub) {
        std::string safeShop = SyncHub::sanitizeShopCode(extractJsonString(req.body, "shopCode", cfg.shopCode));
        EnterCriticalSection(&g_lock);
        g_cfg.shopCode = safeShop;
        saveBridgeConfig(g_cfg);
        LeaveCriticalSection(&g_lock);
        appendLog("Active Sync Shop switched -> " + safeShop);
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"shopCode\":\"" + jsonEscape(safeShop) + "\"}");
    } else if (req.method == "POST" && routePath == "/api/sync/state" && g_syncHub) {
        std::string shopCode = SyncHub::sanitizeShopCode(extractJsonString(req.body, "shopCode", cfg.shopCode));
        int64_t sinceSeq = extractJsonInt64(req.body, "sinceSeq", 0);
        std::string knownSnapId = extractJsonString(req.body, "knownSnapshotId", "");

        auto snap = g_syncHub->loadSnapshot(shopCode);
        bool sendFullSnap = snap.exists && (sinceSeq <= 0 || snap.snapshotId != knownSnapId);
        int64_t effectiveSince = sendFullSnap ? snap.snapshotSeq : sinceSeq;

        int64_t latestSeq = 0;
        auto events = g_syncHub->pullEvents(shopCode, effectiveSince, 5000, latestSeq);

        std::ostringstream oss;
        oss << "{\"ok\":true,\"shopCode\":\"" << jsonEscape(shopCode) << "\",\"latestSeq\":" << latestSeq << ",\"snapshot\":{";
        oss << "\"exists\":" << (snap.exists ? "true" : "false")
            << ",\"snapshotId\":\"" << jsonEscape(snap.snapshotId) << "\""
            << ",\"snapshotSeq\":" << snap.snapshotSeq
            << ",\"actor\":\"" << jsonEscape(snap.actor) << "\""
            << ",\"ts\":" << snap.timestampMs;
        if (sendFullSnap) {
            oss << ",\"backupBase64\":\"" << jsonEscape(snap.backupBase64) << "\"";
        }
        oss << "},\"events\":[";
        for (size_t i = 0; i < events.size(); ++i) {
            if (i > 0) oss << ",";
            const auto& e = events[i];
            oss << "{\"seq\":" << e.seq
                << ",\"eventId\":\"" << jsonEscape(e.eventId) << "\""
                << ",\"deviceId\":\"" << jsonEscape(e.deviceId) << "\""
                << ",\"actor\":\"" << jsonEscape(e.actor) << "\""
                << ",\"ts\":" << e.timestampMs
                << ",\"opType\":\"" << jsonEscape(e.opType) << "\""
                << ",\"payloadBase64\":\"" << jsonEscape(e.payloadBase64) << "\"}";
        }
        oss << "]}";
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
    } else if (req.method == "POST" && routePath == "/api/sync/reset-shop" && g_syncHub) {
        if (!isLocalClient) {
            response = buildHttpResponse(403, "Forbidden", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"تصفير البيانات متاح من الحاسوب مباشرة فقط\"}");
        } else {
            std::string shopCode = SyncHub::sanitizeShopCode(extractJsonString(req.body, "shopCode", cfg.shopCode));
            g_syncHub->resetShop(shopCode);
            appendLog("DATA CENTER RESET -> " + shopCode);
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"message\":\"تم تصفير بيانات المتجر بنجاح\"}");
        }
    } else if (req.method == "POST" && (routePath == "/api/print/a4-images" || routePath == "/api/print/a4-pdf")) {
        std::string requestedPrinter = extractJsonString(req.body, "printer", cfg.defaultA4Printer);
        std::string printer = selectBestA4Printer(requestedPrinter, cfg.defaultA4Printer, getDefaultWindowsPrinter(), listWindowsPrinters());
        std::string title = extractJsonString(req.body, "title", "AlMizan A4 Invoice");
        int copies = extractJsonInt(req.body, "copies", 1);
        bool monochrome = extractJsonInt(req.body, "monochrome", 1) != 0;
        int requestedDpi = extractJsonInt(req.body, "dpi", 600);
        auto pagesB64 = extractJsonStringArray(req.body, "pagesBase64");

        std::string pdfB64 = extractJsonString(req.body, "pdfBase64", "");
        std::string savedPdfPath;
        if (!pdfB64.empty()) {
            auto pdfBytes = base64Decode(pdfB64);
            if (saveArchivedPdf(title, pdfBytes, savedPdfPath)) {
                appendLog("PDF ARCHIVED -> " + savedPdfPath);
            }
        }

        std::vector<std::vector<uint8_t>> decodedPages;
        decodedPages.reserve(pagesB64.size());
        for (const auto& b64 : pagesB64) {
            auto decoded = base64Decode(b64);
            if (!decoded.empty()) decodedPages.push_back(std::move(decoded));
        }

        std::string err;
        bool ok = false;
        if (!decodedPages.empty()) {
            ok = printA4PngPages(printer, title, decodedPages, copies, monochrome, requestedDpi, err);
        } else if (!savedPdfPath.empty() && req.body.find("\"pagesBase64\"") == std::string::npos) {
            std::wstring pdfW = utf8ToWide(savedPdfPath);
            std::wstring prnW = L"\"" + utf8ToWide(printer) + L"\"";
            HINSTANCE res = ShellExecuteW(nullptr, L"printto", pdfW.c_str(), prnW.c_str(), nullptr, SW_HIDE);
            ok = reinterpret_cast<intptr_t>(res) > 32;
            if (!ok) err = "فشلت طباعة PDF المباشرة عبر ويندوز";
        } else {
            err = "لم تصل بيانات صفحات الفاتورة كاملة إلى الجسر";
        }

        if (ok) {
            ++g_jobCount;
            std::string dpiTag = (requestedDpi > 0 ? std::to_string(requestedDpi) + "DPI" : "NATIVE-DPI");
            std::string modeTag = std::string(monochrome ? "B&W " : "COLOR ") + dpiTag;
            appendLog("A4 PRINT OK [" + modeTag + "] | " + title + " -> " + printer);
            std::string body = "{\"ok\":true,\"message\":\"تمت طباعة فاتورة A4 على (" + jsonEscape(printer) + ") بنجاح ✓\",\"pages\":" + std::to_string(decodedPages.size()) + ",\"printer\":\"" + jsonEscape(printer) + "\"}";
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", body);
        } else {
            appendLog("A4 PRINT FAIL | " + title + " -> " + err);
            std::string body = "{\"ok\":false,\"message\":\"" + jsonEscape(err) + "\",\"printer\":\"" + jsonEscape(printer) + "\"}";
            response = buildHttpResponse(500, "Internal Server Error", "application/json; charset=utf-8", body);
        }
    } else if (req.method == "POST" && routePath == "/api/print/reset-queue") {
        std::string requestedPrinter = extractJsonString(req.body, "printer", cfg.defaultA4Printer);
        std::string printer = selectBestA4Printer(requestedPrinter, cfg.defaultA4Printer, getDefaultWindowsPrinter(), listWindowsPrinters());
        std::string msg;
        bool ok = resetPrinterQueue(printer, msg);
        appendLog(std::string(ok ? "QUEUE RESET OK | " : "QUEUE RESET FAIL | ") + msg);
        std::string body = "{\"ok\":" + std::string(ok ? "true" : "false") + ",\"message\":\"" + jsonEscape(msg) + "\",\"printer\":\"" + jsonEscape(printer) + "\"}";
        response = buildHttpResponse(ok ? 200 : 500, ok ? "OK" : "Internal Server Error", "application/json; charset=utf-8", body);
    } else if (req.method == "POST" && routePath == "/api/print/tspl-raw") {
        std::string printer = extractJsonString(req.body, "printer", cfg.defaultTsplPrinter);
        if (printer.empty()) printer = cfg.defaultTsplPrinter;
        std::string title = extractJsonString(req.body, "title", "AlMizan TSPL Label");
        std::string rawB64 = extractJsonString(req.body, "rawBase64", "");
        auto rawBytes = base64Decode(rawB64);

        std::string err;
        bool ok = printRawTsplBytes(printer, title, rawBytes, err);
        if (ok) {
            ++g_jobCount;
            appendLog("TSPL PRINT OK | " + title + " | " + std::to_string(rawBytes.size()) + " bytes -> " + printer);
            std::string body = "{\"ok\":true,\"message\":\"تمت طباعة ملصق الباركود TSPL بنجاح ✓\",\"bytes\":" + std::to_string(rawBytes.size()) + ",\"printer\":\"" + jsonEscape(printer) + "\"}";
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", body);
        } else {
            appendLog("TSPL PRINT FAIL | " + title + " -> " + err);
            std::string body = "{\"ok\":false,\"message\":\"" + jsonEscape(err) + "\"}";
            response = buildHttpResponse(500, "Internal Server Error", "application/json; charset=utf-8", body);
        }
    } else if (req.method == "POST" && routePath == "/api/print/label-pdf") {
        std::string printer = extractJsonString(req.body, "printer", cfg.defaultTsplPrinter);
        if (printer.empty()) printer = cfg.defaultTsplPrinter;
        std::string title = extractJsonString(req.body, "title", "AlMizan Vector Label");
        int copies = extractJsonInt(req.body, "copies", 1);
        int widthMm = extractJsonInt(req.body, "widthMm", 50);
        int heightMm = extractJsonInt(req.body, "heightMm", 30);
        int requestedDpi = extractJsonInt(req.body, "dpi", 600);
        auto pagesB64 = extractJsonStringArray(req.body, "pagesBase64");

        std::string pdfB64 = extractJsonString(req.body, "pdfBase64", "");
        std::string savedPdfPath;
        if (!pdfB64.empty()) {
            auto pdfBytes = base64Decode(pdfB64);
            if (saveArchivedPdf(title, pdfBytes, savedPdfPath)) {
                appendLog("VECTOR LABEL PDF ARCHIVED -> " + savedPdfPath);
            }
        }

        std::vector<std::vector<uint8_t>> decodedPages;
        decodedPages.reserve(pagesB64.size());
        for (const auto& b64 : pagesB64) {
            auto decoded = base64Decode(b64);
            if (!decoded.empty()) decodedPages.push_back(std::move(decoded));
        }

        std::string err;
        bool ok = printVectorLabelPages(printer, title, decodedPages, widthMm, heightMm, copies, requestedDpi, err);
        if (ok) {
            ++g_jobCount;
            appendLog("VECTOR LABEL PRINT OK [" + std::to_string(widthMm) + "x" + std::to_string(heightMm) + "mm x" + std::to_string(copies) + "] | " + title + " -> " + printer);
            std::string body = "{\"ok\":true,\"message\":\"تمت طباعة الملصق الحراري (PDF متجهي • " + std::to_string(widthMm) + "×" + std::to_string(heightMm) + " مم) بنجاح ✓\",\"printer\":\"" + jsonEscape(printer) + "\"}";
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", body);
        } else {
            appendLog("VECTOR LABEL PRINT FAIL | " + title + " -> " + err);
            std::string body = "{\"ok\":false,\"message\":\"" + jsonEscape(err) + "\"}";
            response = buildHttpResponse(500, "Internal Server Error", "application/json; charset=utf-8", body);
        }
    } else if (req.method == "POST" && routePath == "/api/print/test-a4") {
        std::string requestedPrinter = extractJsonString(req.body, "printer", cfg.defaultA4Printer);
        std::string printer = selectBestA4Printer(requestedPrinter, cfg.defaultA4Printer, getDefaultWindowsPrinter(), listWindowsPrinters());
        std::string url = "http://" + getLocalLanIpUtf8() + ":" + std::to_string(cfg.port);
        std::string err;
        bool ok = printTestA4Page(printer, url, err);
        if (ok) {
            ++g_jobCount;
            appendLog("TEST A4 OK -> " + printer);
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"message\":\"تم إرسال صفحة الاختبار A4 إلى (" + jsonEscape(printer) + ") بنجاح ✓\"}");
        } else {
            appendLog("TEST A4 FAIL -> " + err);
            response = buildHttpResponse(500, "Internal Server Error", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"" + jsonEscape(err) + "\"}");
        }
    } else if (req.method == "POST" && routePath == "/api/print/test-tspl") {
        std::string printer = extractJsonString(req.body, "printer", cfg.defaultTsplPrinter);
        if (printer.empty()) printer = cfg.defaultTsplPrinter;
        auto bytes = buildTestTsplLabel(50, 30, 2, "AL-MIZAN ERP", "ALM-2026-001", "15,000 IQD");
        std::string err;
        bool ok = printRawTsplBytes(printer, "AlMizan TSPL Test", bytes, err);
        if (ok) {
            ++g_jobCount;
            appendLog("TEST TSPL OK -> " + printer);
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", "{\"ok\":true,\"message\":\"تم إرسال ملصق الاختبار TSPL بنجاح ✓\"}");
        } else {
            appendLog("TEST TSPL FAIL -> " + err);
            response = buildHttpResponse(500, "Internal Server Error", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"" + jsonEscape(err) + "\"}");
        }
    } else if (req.method == "POST" && routePath == "/api/sync/push" && g_syncHub) {
        std::string shopCode = extractJsonString(req.body, "shopCode", cfg.shopCode);
        SyncHubEvent ev;
        ev.eventId = extractJsonString(req.body, "eventId", "");
        ev.deviceId = extractJsonString(req.body, "deviceId", "");
        ev.actor = extractJsonString(req.body, "actor", "");
        ev.timestampMs = extractJsonInt64(req.body, "ts", 0);
        ev.opType = extractJsonString(req.body, "opType", "");
        ev.payloadBase64 = extractJsonString(req.body, "payloadBase64", "");

        int64_t seq = 0;
        bool dup = false;
        if (g_syncHub->pushEvent(shopCode, ev, seq, dup)) {
            if (!dup) {
                appendLog("SYNC #" + std::to_string(seq) + " [" + ev.opType + "] (" + ev.deviceId + ") by " + ev.actor);
            }
            std::ostringstream oss;
            oss << "{\"ok\":true,\"seq\":" << seq << ",\"duplicate\":" << (dup ? "true" : "false") << "}";
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
        } else {
            response = buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"بيانات حدث المزامنة غير مكتملة\"}");
        }
    } else if (req.method == "POST" && routePath == "/api/sync/pull" && g_syncHub) {
        std::string shopCode = extractJsonString(req.body, "shopCode", cfg.shopCode);
        int64_t sinceSeq = extractJsonInt64(req.body, "since", 0);
        int limit = std::max(1, std::min(extractJsonInt(req.body, "limit", 100), 250));
        int64_t latestSeq = 0;
        auto events = g_syncHub->pullEvents(shopCode, sinceSeq, static_cast<size_t>(limit), latestSeq);
        auto snap = g_syncHub->loadSnapshot(shopCode);

        std::ostringstream oss;
        oss << "{\"ok\":true,\"latestSeq\":" << latestSeq
            << ",\"hasSnapshot\":" << (snap.exists ? "true" : "false")
            << ",\"snapshotId\":\"" << jsonEscape(snap.snapshotId) << "\""
            << ",\"snapshotSeq\":" << snap.snapshotSeq
            << ",\"events\":[";
        for (size_t i = 0; i < events.size(); ++i) {
            if (i > 0) oss << ",";
            const auto& e = events[i];
            oss << "{\"seq\":" << e.seq
                << ",\"eventId\":\"" << jsonEscape(e.eventId) << "\""
                << ",\"deviceId\":\"" << jsonEscape(e.deviceId) << "\""
                << ",\"actor\":\"" << jsonEscape(e.actor) << "\""
                << ",\"ts\":" << e.timestampMs
                << ",\"opType\":\"" << jsonEscape(e.opType) << "\""
                << ",\"payloadBase64\":\"" << jsonEscape(e.payloadBase64) << "\"}";
        }
        oss << "]}";
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
    } else if (req.method == "POST" && routePath == "/api/sync/snapshot" && g_syncHub) {
        std::string shopCode = extractJsonString(req.body, "shopCode", cfg.shopCode);
        std::string snapId = extractJsonString(req.body, "snapshotId", "");
        std::string actor = extractJsonString(req.body, "actor", "");
        int64_t ts = extractJsonInt64(req.body, "ts", 0);
        std::string backupB64 = extractJsonString(req.body, "backupBase64", "");
        int64_t snapSeq = 0;
        if (g_syncHub->saveSnapshot(shopCode, snapId, actor, ts, backupB64, snapSeq)) {
            appendLog("SYNC SNAPSHOT SAVED (" + shopCode + ") seq=" + std::to_string(snapSeq) + " by " + actor);
            std::ostringstream oss;
            oss << "{\"ok\":true,\"snapshotId\":\"" << jsonEscape(snapId) << "\",\"snapshotSeq\":" << snapSeq << "}";
            response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
        } else {
            response = buildHttpResponse(400, "Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"تعذر حفظ نسخة المزامنة الأساسية\"}");
        }
    } else if (req.method == "POST" && routePath == "/api/sync/snapshot-get" && g_syncHub) {
        std::string shopCode = extractJsonString(req.body, "shopCode", cfg.shopCode);
        auto snap = g_syncHub->loadSnapshot(shopCode);
        std::ostringstream oss;
        oss << "{\"ok\":true,\"hasSnapshot\":" << (snap.exists ? "true" : "false")
            << ",\"snapshotId\":\"" << jsonEscape(snap.snapshotId) << "\""
            << ",\"snapshotSeq\":" << snap.snapshotSeq
            << ",\"actor\":\"" << jsonEscape(snap.actor) << "\""
            << ",\"ts\":" << snap.timestampMs
            << ",\"backupBase64\":\"" << jsonEscape(snap.backupBase64) << "\"}";
        response = buildHttpResponse(200, "OK", "application/json; charset=utf-8", oss.str());
    } else {
        response = buildHttpResponse(404, "Not Found", "application/json; charset=utf-8", "{\"ok\":false,\"message\":\"Endpoint not found\"}");
    }

    sendAll(client, response);
    closesocket(client);
}

DWORD WINAPI clientWorkerThread(LPVOID param) {
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    auto* args = reinterpret_cast<ClientConnArgs*>(param);
    SOCKET s = args->sock;
    bool isLocal = args->isLocal;
    delete args;
    handleHttpClient(s, isLocal);
    CoUninitialize();
    return 0;
}

DWORD WINAPI httpServerThread(LPVOID) {
    EnterCriticalSection(&g_lock);
    int port = g_cfg.port;
    LeaveCriticalSection(&g_lock);

    SOCKET ls = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (ls == INVALID_SOCKET) {
        appendLog("ERROR: Failed to create HTTP socket");
        return 1;
    }

    int opt = 1;
    setsockopt(ls, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&opt), sizeof(opt));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = INADDR_ANY;
    addr.sin_port = htons(static_cast<u_short>(port));

    if (bind(ls, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) == SOCKET_ERROR || listen(ls, 24) == SOCKET_ERROR) {
        appendLog("ERROR: Port " + std::to_string(port) + " is already in use!");
        closesocket(ls);
        return 1;
    }

    g_httpListenSock = ls;
    appendLog("Al-Mizan Desktop ERP & Data Sync Hub listening on http://" + getLocalLanIpUtf8() + ":" + std::to_string(port));

    while (g_running.load()) {
        sockaddr_in cliAddr{};
        int cliLen = sizeof(cliAddr);
        SOCKET cli = accept(ls, reinterpret_cast<sockaddr*>(&cliAddr), &cliLen);
        if (cli == INVALID_SOCKET) {
            if (!g_running.load()) break;
            continue;
        }
        bool isLocal = (cliAddr.sin_addr.s_addr == htonl(INADDR_LOOPBACK));
        auto* args = new ClientConnArgs{cli, isLocal};
        HANDLE th = CreateThread(nullptr, 0, clientWorkerThread, args, 0, nullptr);
        if (th) CloseHandle(th);
        else {
            delete args;
            closesocket(cli);
        }
    }

    closesocket(ls);
    return 0;
}

DWORD WINAPI udpDiscoveryThread(LPVOID) {
    SOCKET us = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (us == INVALID_SOCKET) return 1;

    int opt = 1;
    setsockopt(us, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&opt), sizeof(opt));
    setsockopt(us, SOL_SOCKET, SO_BROADCAST, reinterpret_cast<const char*>(&opt), sizeof(opt));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = INADDR_ANY;
    addr.sin_port = htons(9192);

    if (bind(us, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) == SOCKET_ERROR) {
        closesocket(us);
        return 1;
    }

    g_udpSock = us;
    appendLog("UDP Auto-Discovery active on port 9192");

    char buf[512];
    while (g_running.load()) {
        sockaddr_in from{};
        int fromLen = sizeof(from);
        int n = recvfrom(us, buf, sizeof(buf) - 1, 0, reinterpret_cast<sockaddr*>(&from), &fromLen);
        if (n <= 0) {
            if (!g_running.load()) break;
            continue;
        }
        buf[n] = '\0';
        std::string msg(buf, static_cast<size_t>(n));
        if (msg.find("ALMIZAN_BRIDGE_DISCOVER") != std::string::npos) {
            EnterCriticalSection(&g_lock);
            BridgeConfig cfg = g_cfg;
            LeaveCriticalSection(&g_lock);

            std::ostringstream reply;
            reply << "{\"app\":\"AlMizanDesktopERP\",\"version\":\"1.7.0\",\"desktopErp\":true,\"syncHub\":true,"
                  << "\"host\":\"" << jsonEscape(getComputerNameUtf8()) << "\","
                  << "\"ip\":\"" << jsonEscape(getLocalLanIpUtf8()) << "\","
                  << "\"port\":" << cfg.port << ","
                  << "\"shopCode\":\"" << jsonEscape(cfg.shopCode) << "\","
                  << "\"defaultA4\":\"" << jsonEscape(cfg.defaultA4Printer) << "\","
                  << "\"defaultTspl\":\"" << jsonEscape(cfg.defaultTsplPrinter) << "\"}";
            std::string repStr = reply.str();
            sendto(us, repStr.data(), static_cast<int>(repStr.size()), 0, reinterpret_cast<sockaddr*>(&from), fromLen);
        }
    }

    closesocket(us);
    return 0;
}

void populatePrintersUi(HWND hwnd) {
    HWND cbA4 = GetDlgItem(hwnd, IDC_COMBO_A4);
    HWND cbTspl = GetDlgItem(hwnd, IDC_COMBO_TSPL);
    SendMessageW(cbA4, CB_RESETCONTENT, 0, 0);
    SendMessageW(cbTspl, CB_RESETCONTENT, 0, 0);

    auto printers = listWindowsPrinters();
    EnterCriticalSection(&g_lock);
    std::string selA4 = g_cfg.defaultA4Printer;
    std::string selTspl = g_cfg.defaultTsplPrinter;
    LeaveCriticalSection(&g_lock);

    std::string bestA4 = selectBestA4Printer(selA4, selA4, getDefaultWindowsPrinter(), printers);
    int a4Idx = 0;
    int tsplIdx = 0;
    for (size_t i = 0; i < printers.size(); ++i) {
        std::wstring wp = utf8ToWide(printers[i]);
        SendMessageW(cbA4, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(wp.c_str()));
        SendMessageW(cbTspl, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(wp.c_str()));
        if (printers[i] == bestA4) a4Idx = static_cast<int>(i);
        if (printers[i] == selTspl) tsplIdx = static_cast<int>(i);
    }
    if (!printers.empty()) {
        SendMessageW(cbA4, CB_SETCURSEL, a4Idx, 0);
        SendMessageW(cbTspl, CB_SETCURSEL, tsplIdx, 0);
    }
}

std::string getComboSelectionUtf8(HWND combo) {
    int idx = static_cast<int>(SendMessageW(combo, CB_GETCURSEL, 0, 0));
    if (idx < 0) return "";
    int len = static_cast<int>(SendMessageW(combo, CB_GETLBTEXTLEN, idx, 0));
    if (len <= 0) return "";
    std::wstring buf(static_cast<size_t>(len) + 1, L'\0');
    SendMessageW(combo, CB_GETLBTEXT, idx, reinterpret_cast<LPARAM>(&buf[0]));
    buf.resize(static_cast<size_t>(len));
    return wideToUtf8(buf);
}

std::string getEditTextUtf8(HWND edit) {
    int len = GetWindowTextLengthW(edit);
    if (len <= 0) return "";
    std::wstring buf(static_cast<size_t>(len) + 1, L'\0');
    GetWindowTextW(edit, &buf[0], len + 1);
    buf.resize(static_cast<size_t>(len));
    return wideToUtf8(buf);
}

void refreshLogBox(HWND hwnd) {
    HWND logEdit = GetDlgItem(hwnd, IDC_EDIT_LOG);
    if (!logEdit) return;
    EnterCriticalSection(&g_lock);
    std::ostringstream oss;
    for (const auto& line : g_logs) {
        oss << line << "\r\n";
    }
    LeaveCriticalSection(&g_lock);
    std::wstring wtext = utf8ToWide(oss.str());
    SetWindowTextW(logEdit, wtext.c_str());
}

void addTrayIcon(HWND hwnd) {
    g_nid.cbSize = sizeof(NOTIFYICONDATAW);
    g_nid.hWnd = hwnd;
    g_nid.uID = 1;
    g_nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    g_nid.uCallbackMessage = WM_TRAYICON;
    g_nid.hIcon = LoadIconW(GetModuleHandleW(nullptr), MAKEINTRESOURCEW(1));
    if (!g_nid.hIcon) g_nid.hIcon = LoadIconW(nullptr, IDI_APPLICATION);
    wcscpy_s(g_nid.szTip, L"Al-Mizan Desktop ERP + Print & Sync Hub (Win7 32-bit)");
    Shell_NotifyIconW(NIM_ADD, &g_nid);
}

void removeTrayIcon() {
    Shell_NotifyIconW(NIM_DELETE, &g_nid);
}

LRESULT CALLBACK MainWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_CREATE: {
            g_font = CreateFontW(-14, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_SWISS, L"Tahoma");
            g_fontBold = CreateFontW(-15, 0, 0, 0, FW_BOLD, FALSE, FALSE, FALSE, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_SWISS, L"Tahoma");

            auto makeCtrl = [&](const wchar_t* cls, const wchar_t* text, DWORD style, int x, int y, int w, int h, int id, bool bold = false) -> HWND {
                HWND c = CreateWindowExW(0, cls, text, WS_CHILD | WS_VISIBLE | style, x, y, w, h, hwnd, reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)), GetModuleHandleW(nullptr), nullptr);
                SendMessageW(c, WM_SETFONT, reinterpret_cast<WPARAM>(bold ? g_fontBold : g_font), TRUE);
                return c;
            };

            std::wstring addrBanner = L"نظام الميزان للمحاسبة ومركز البيانات والطباعة (Win7 32-bit)  |  http://" + utf8ToWide(getLocalLanIpUtf8()) + L":" + std::to_wstring(g_cfg.port);
            makeCtrl(L"STATIC", addrBanner.c_str(), SS_CENTER | SS_CENTERIMAGE, 16, 10, 568, 28, IDC_STATIC_ADDR, true);

            // Prominent Primary Button: Launch Full Desktop Accounting ERP
            makeCtrl(L"BUTTON", L"فتح برنامج الميزان للمحاسبة الكامل (الفواتير، المخزون، المصاريف، التقارير، وربط الهواتف)", BS_DEFPUSHBUTTON | WS_TABSTOP, 16, 44, 568, 38, IDC_BTN_OPEN_ERP, true);

            makeCtrl(L"STATIC", L"طابعة الفواتير A4:", SS_RIGHT, 405, 96, 175, 22, 0, true);
            makeCtrl(L"COMBOBOX", L"", CBS_DROPDOWNLIST | WS_VSCROLL | WS_TABSTOP, 16, 92, 380, 220, IDC_COMBO_A4);

            makeCtrl(L"STATIC", L"طابعة الباركود الحرارية TSPL:", SS_RIGHT, 405, 132, 175, 22, 0, true);
            makeCtrl(L"COMBOBOX", L"", CBS_DROPDOWNLIST | WS_VSCROLL | WS_TABSTOP, 16, 128, 380, 220, IDC_COMBO_TSPL);

            makeCtrl(L"STATIC", L"المنفذ (Port):", SS_RIGHT, 470, 168, 110, 22, 0);
            makeCtrl(L"EDIT", std::to_wstring(g_cfg.port).c_str(), WS_BORDER | ES_NUMBER | WS_TABSTOP, 380, 165, 85, 24, IDC_EDIT_PORT);

            makeCtrl(L"STATIC", L"رمز الحماية (اختياري):", SS_RIGHT, 226, 168, 145, 22, 0);
            makeCtrl(L"EDIT", utf8ToWide(g_cfg.authToken).c_str(), WS_BORDER | WS_TABSTOP, 16, 165, 204, 24, IDC_EDIT_TOKEN);

            HWND chkStart = makeCtrl(L"BUTTON", L"تشغيل تلقائي مع بدء ويندوز (Auto-Start)", BS_AUTOCHECKBOX | WS_TABSTOP, 300, 198, 284, 22, IDC_CHK_AUTOSTART);
            SendMessageW(chkStart, BM_SETCHECK, isAutoStartEnabled() ? BST_CHECKED : BST_UNCHECKED, 0);

            HWND chkOpen = makeCtrl(L"BUTTON", L"فتح برنامج المحاسبة تلقائياً عند التشغيل", BS_AUTOCHECKBOX | WS_TABSTOP, 16, 198, 276, 22, IDC_CHK_AUTOOPEN);
            SendMessageW(chkOpen, BM_SETCHECK, g_cfg.autoOpenApp ? BST_CHECKED : BST_UNCHECKED, 0);

            makeCtrl(L"BUTTON", L"حفظ الإعدادات", BS_PUSHBUTTON | WS_TABSTOP, 448, 228, 136, 32, IDC_BTN_SAVE, true);
            makeCtrl(L"BUTTON", L"تحديث الطابعات", BS_PUSHBUTTON | WS_TABSTOP, 308, 228, 132, 32, IDC_BTN_REFRESH);
            makeCtrl(L"BUTTON", L"تجربة طباعة A4", BS_PUSHBUTTON | WS_TABSTOP, 162, 228, 138, 32, IDC_BTN_TEST_A4);
            makeCtrl(L"BUTTON", L"تجربة باركود TSPL", BS_PUSHBUTTON | WS_TABSTOP, 16, 228, 138, 32, IDC_BTN_TEST_TSPL);

            makeCtrl(L"STATIC", L"سجل المزامنة والطباعة المباشر (عند الإغلاق يستمر مركز البيانات بالعمل في شريط المهام):", SS_RIGHT, 16, 268, 568, 20, 0);
            makeCtrl(L"EDIT", L"", WS_BORDER | WS_VSCROLL | ES_MULTILINE | ES_AUTOVSCROLL | ES_READONLY, 16, 290, 568, 180, IDC_EDIT_LOG);

            populatePrintersUi(hwnd);
            addTrayIcon(hwnd);
            refreshLogBox(hwnd);
            return 0;
        }
        case WM_TIMER:
            if (wParam == IDT_AUTO_OPEN_ERP) {
                KillTimer(hwnd, IDT_AUTO_OPEN_ERP);
                launchDesktopErpWindow(hwnd);
            }
            return 0;

        case WM_LOG_UPDATED:
            refreshLogBox(hwnd);
            return 0;

        case WM_COMMAND: {
            int id = LOWORD(wParam);
            if (id == IDC_BTN_REFRESH) {
                populatePrintersUi(hwnd);
                appendLog("Refreshed Windows printer list");
            } else if (id == IDC_BTN_SAVE) {
                std::string a4 = getComboSelectionUtf8(GetDlgItem(hwnd, IDC_COMBO_A4));
                std::string tspl = getComboSelectionUtf8(GetDlgItem(hwnd, IDC_COMBO_TSPL));
                std::string portStr = getEditTextUtf8(GetDlgItem(hwnd, IDC_EDIT_PORT));
                std::string tok = getEditTextUtf8(GetDlgItem(hwnd, IDC_EDIT_TOKEN));
                int newPort = 9191;
                try { newPort = std::stoi(portStr); } catch (...) {}
                if (newPort < 1024 || newPort > 65535) newPort = 9191;

                bool autoStart = (SendMessageW(GetDlgItem(hwnd, IDC_CHK_AUTOSTART), BM_GETCHECK, 0, 0) == BST_CHECKED);
                bool autoOpen = (SendMessageW(GetDlgItem(hwnd, IDC_CHK_AUTOOPEN), BM_GETCHECK, 0, 0) == BST_CHECKED);
                setAutoStartEnabled(autoStart);

                EnterCriticalSection(&g_lock);
                g_cfg.defaultA4Printer = a4;
                g_cfg.defaultTsplPrinter = tspl;
                g_cfg.port = newPort;
                g_cfg.authToken = tok;
                g_cfg.autoOpenApp = autoOpen;
                saveBridgeConfig(g_cfg);
                LeaveCriticalSection(&g_lock);

                appendLog("Saved settings | A4: " + a4 + " | TSPL: " + tspl);
                MessageBoxW(hwnd, L"تم حفظ الإعدادات بنجاح!\n(إذا غيرت رقم المنفذ أعد تشغيل البرنامج).", L"نظام الميزان", MB_OK | MB_ICONINFORMATION);
            } else if (id == IDC_BTN_TEST_A4) {
                std::string a4 = getComboSelectionUtf8(GetDlgItem(hwnd, IDC_COMBO_A4));
                std::string err;
                std::string url = "http://" + getLocalLanIpUtf8() + ":" + std::to_string(g_cfg.port);
                if (printTestA4Page(a4, url, err)) {
                    appendLog("TEST A4 OK -> " + a4);
                    MessageBoxW(hwnd, L"تم إرسال صفحة اختبار A4 للطابعة بنجاح!", L"اختبار A4", MB_OK | MB_ICONINFORMATION);
                } else {
                    appendLog("TEST A4 FAIL -> " + err);
                    MessageBoxW(hwnd, utf8ToWide(err).c_str(), L"خطأ طباعة A4", MB_OK | MB_ICONERROR);
                }
            } else if (id == IDC_BTN_TEST_TSPL) {
                std::string tspl = getComboSelectionUtf8(GetDlgItem(hwnd, IDC_COMBO_TSPL));
                auto bytes = buildTestTsplLabel(50, 30, 2, "AL-MIZAN ERP", "ALM-2026-001", "15,000 IQD");
                std::string err;
                if (printRawTsplBytes(tspl, "AlMizan TSPL Test", bytes, err)) {
                    appendLog("TEST TSPL OK -> " + tspl);
                    MessageBoxW(hwnd, L"تم إرسال ملصق باركود TSPL تجريبي للطابعة بنجاح!", L"اختبار TSPL", MB_OK | MB_ICONINFORMATION);
                } else {
                    appendLog("TEST TSPL FAIL -> " + err);
                    MessageBoxW(hwnd, utf8ToWide(err).c_str(), L"خطأ طباعة TSPL", MB_OK | MB_ICONERROR);
                }
            } else if (id == IDC_BTN_OPEN_ERP || id == ID_TRAY_OPEN_ERP) {
                launchDesktopErpWindow(hwnd);
            } else if (id == ID_TRAY_SHOW) {
                ShowWindow(hwnd, SW_RESTORE);
                SetForegroundWindow(hwnd);
            } else if (id == ID_TRAY_EXIT) {
                g_reallyExit = true;
                DestroyWindow(hwnd);
            }
            return 0;
        }

        case WM_TRAYICON: {
            if (lParam == WM_LBUTTONDBLCLK) {
                launchDesktopErpWindow(hwnd);
            } else if (lParam == WM_RBUTTONUP) {
                POINT pt{};
                GetCursorPos(&pt);
                HMENU menu = CreatePopupMenu();
                AppendMenuW(menu, MF_STRING, ID_TRAY_OPEN_ERP, L"فتح برنامج الميزان للمحاسبة الكامل");
                AppendMenuW(menu, MF_STRING, ID_TRAY_SHOW, L"إظهار نافذة الجسر والطابعات");
                AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
                AppendMenuW(menu, MF_STRING, ID_TRAY_EXIT, L"إيقاف وإغلاق البرنامج نهائياً");
                SetForegroundWindow(hwnd);
                TrackPopupMenu(menu, TPM_RIGHTBUTTON, pt.x, pt.y, 0, hwnd, nullptr);
                DestroyMenu(menu);
            }
            return 0;
        }

        case WM_CLOSE:
            if (!g_reallyExit) {
                ShowWindow(hwnd, SW_HIDE);
                return 0;
            }
            DestroyWindow(hwnd);
            return 0;

        case WM_DESTROY:
            removeTrayIcon();
            if (g_font) DeleteObject(g_font);
            if (g_fontBold) DeleteObject(g_fontBold);
            PostQuitMessage(0);
            return 0;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

} // namespace

int WINAPI wWinMain(HINSTANCE hInstance, HINSTANCE, LPWSTR lpCmdLine, int nCmdShow) {
    HANDLE hMutex = CreateMutexW(nullptr, TRUE, L"Global\\AlMizanPrintBridgeSingleInstance");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        // Already running — directly open the Desktop ERP window for convenience!
        BridgeConfig existingCfg = loadBridgeConfig();
        std::wstring url = L"http://127.0.0.1:" + std::to_wstring(existingCfg.port) + L"/";
        ShellExecuteW(nullptr, L"open", url.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
        return 0;
    }

    InitializeCriticalSection(&g_lock);
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

    WSADATA wsa{};
    WSAStartup(MAKEWORD(2, 2), &wsa);

    ULONG_PTR gdiplusToken = 0;
    Gdiplus::GdiplusStartupInput gdiInput;
    Gdiplus::GdiplusStartup(&gdiplusToken, &gdiInput, nullptr);

    g_cfg = loadBridgeConfig();
    saveBridgeConfig(g_cfg);

    {
        wchar_t exePath[MAX_PATH] = {0};
        GetModuleFileNameW(nullptr, exePath, MAX_PATH);
        std::wstring p(exePath);
        size_t sl = p.find_last_of(L"\\/");
        std::wstring dir = (sl != std::wstring::npos) ? p.substr(0, sl + 1) : L"";
        g_syncHub = new SyncHub(wideToUtf8(dir + L"sync_data"));
    }

    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(WNDCLASSEXW);
    wc.lpfnWndProc = MainWndProc;
    wc.hInstance = hInstance;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_BTNFACE + 1);
    wc.hIcon = LoadIconW(hInstance, MAKEINTRESOURCEW(1));
    wc.lpszClassName = L"AlMizanPrintBridgeWin7Class";
    RegisterClassExW(&wc);

    g_mainWnd = CreateWindowExW(
        0,
        wc.lpszClassName,
        L"نظام الميزان للمحاسبة المتكامل وجسر الطباعة والمزامنة v1.7.0 — Windows 7 (32-bit)",
        WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX,
        CW_USEDEFAULT, CW_USEDEFAULT, 612, 520,
        nullptr, nullptr, hInstance, nullptr
    );

    bool startMinimized = (lpCmdLine && wcsstr(lpCmdLine, L"--minimized") != nullptr);
    ShowWindow(g_mainWnd, startMinimized ? SW_HIDE : nCmdShow);
    UpdateWindow(g_mainWnd);

    HANDLE hHttp = CreateThread(nullptr, 0, httpServerThread, nullptr, 0, nullptr);
    HANDLE hUdp = CreateThread(nullptr, 0, udpDiscoveryThread, nullptr, 0, nullptr);

    if (!startMinimized && g_cfg.autoOpenApp) {
        SetTimer(g_mainWnd, IDT_AUTO_OPEN_ERP, 450, nullptr);
    }

    MSG msg{};
    while (GetMessageW(&msg, nullptr, 0, 0)) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }

    g_running.store(false);
    if (g_httpListenSock != INVALID_SOCKET) closesocket(g_httpListenSock);
    if (g_udpSock != INVALID_SOCKET) closesocket(g_udpSock);
    if (hHttp) { WaitForSingleObject(hHttp, 1500); CloseHandle(hHttp); }
    if (hUdp) { WaitForSingleObject(hUdp, 1500); CloseHandle(hUdp); }

    delete g_syncHub;
    g_syncHub = nullptr;
    Gdiplus::GdiplusShutdown(gdiplusToken);
    WSACleanup();
    CoUninitialize();
    DeleteCriticalSection(&g_lock);
    if (hMutex) CloseHandle(hMutex);
    return 0;
}
