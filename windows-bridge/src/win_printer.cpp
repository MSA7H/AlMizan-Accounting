#define _WIN32_WINNT 0x0601
#define WIN32_LEAN_AND_MEAN

#include "win_printer.h"
#include "bridge_protocol.h"

#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <winspool.h>
#include <objidl.h>
#include <gdiplus.h>
#include <iphlpapi.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <sstream>

namespace almizan {

std::wstring utf8ToWide(const std::string& utf8) {
    if (utf8.empty()) return L"";
    int needed = MultiByteToWideChar(CP_UTF8, 0, utf8.data(), static_cast<int>(utf8.size()), nullptr, 0);
    if (needed <= 0) return L"";
    std::wstring wide(static_cast<size_t>(needed), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.data(), static_cast<int>(utf8.size()), &wide[0], needed);
    return wide;
}

std::string wideToUtf8(const std::wstring& wide) {
    if (wide.empty()) return "";
    int needed = WideCharToMultiByte(CP_UTF8, 0, wide.data(), static_cast<int>(wide.size()), nullptr, 0, nullptr, nullptr);
    if (needed <= 0) return "";
    std::string utf8(static_cast<size_t>(needed), '\0');
    WideCharToMultiByte(CP_UTF8, 0, wide.data(), static_cast<int>(wide.size()), &utf8[0], needed, nullptr, nullptr);
    return utf8;
}

static std::wstring getConfigIniPath() {
    wchar_t exePath[MAX_PATH] = {0};
    GetModuleFileNameW(nullptr, exePath, MAX_PATH);
    std::wstring path(exePath);
    size_t slash = path.find_last_of(L"\\/");
    if (slash != std::wstring::npos) {
        path = path.substr(0, slash + 1);
    } else {
        path.clear();
    }
    return path + L"bridge_config.ini";
}

std::vector<std::string> listWindowsPrinters() {
    std::vector<std::string> printers;
    DWORD needed = 0;
    DWORD returned = 0;
    DWORD flags = PRINTER_ENUM_LOCAL | PRINTER_ENUM_CONNECTIONS;
    EnumPrintersW(flags, nullptr, 2, nullptr, 0, &needed, &returned);
    if (needed == 0) return printers;

    std::vector<uint8_t> buffer(needed);
    if (EnumPrintersW(flags, nullptr, 2, buffer.data(), needed, &needed, &returned)) {
        auto* info = reinterpret_cast<PRINTER_INFO_2W*>(buffer.data());
        for (DWORD i = 0; i < returned; ++i) {
            if (info[i].pPrinterName && info[i].pPrinterName[0] != L'\0') {
                printers.push_back(wideToUtf8(info[i].pPrinterName));
            }
        }
    }
    return printers;
}

std::string getDefaultWindowsPrinter() {
    DWORD size = 0;
    GetDefaultPrinterW(nullptr, &size);
    if (size == 0) return "";
    std::wstring buf(size, L'\0');
    if (GetDefaultPrinterW(&buf[0], &size)) {
        if (!buf.empty() && buf.back() == L'\0') buf.pop_back();
        return wideToUtf8(buf);
    }
    return "";
}

std::string getComputerNameUtf8() {
    wchar_t buf[MAX_COMPUTERNAME_LENGTH + 1] = {0};
    DWORD len = MAX_COMPUTERNAME_LENGTH + 1;
    if (GetComputerNameW(buf, &len)) {
        return wideToUtf8(buf);
    }
    return "Windows-PC";
}

std::string getLocalLanIpUtf8() {
    ULONG bufLen = sizeof(IP_ADAPTER_INFO) * 16;
    std::vector<uint8_t> buf(bufLen);
    auto* adapters = reinterpret_cast<PIP_ADAPTER_INFO>(buf.data());
    DWORD ret = GetAdaptersInfo(adapters, &bufLen);
    if (ret == ERROR_BUFFER_OVERFLOW) {
        buf.resize(bufLen);
        adapters = reinterpret_cast<PIP_ADAPTER_INFO>(buf.data());
        ret = GetAdaptersInfo(adapters, &bufLen);
    }
    std::string fallback = "127.0.0.1";
    if (ret == NO_ERROR) {
        for (PIP_ADAPTER_INFO a = adapters; a != nullptr; a = a->Next) {
            std::string ip = a->IpAddressList.IpAddress.String;
            if (ip.empty() || ip == "0.0.0.0" || ip == "127.0.0.1") continue;
            if (ip.rfind("192.168.", 0) == 0 || ip.rfind("10.", 0) == 0 || ip.rfind("172.", 0) == 0) {
                return ip;
            }
            fallback = ip;
        }
    }
    return fallback;
}

BridgeConfig loadBridgeConfig() {
    BridgeConfig cfg;
    std::wstring ini = getConfigIniPath();
    cfg.port = GetPrivateProfileIntW(L"Bridge", L"Port", 9191, ini.c_str());
    if (cfg.port < 1024 || cfg.port > 65535) cfg.port = 9191;

    wchar_t buf[512] = {0};
    GetPrivateProfileStringW(L"Bridge", L"DefaultA4Printer", L"", buf, 512, ini.c_str());
    cfg.defaultA4Printer = wideToUtf8(buf);

    memset(buf, 0, sizeof(buf));
    GetPrivateProfileStringW(L"Bridge", L"DefaultTsplPrinter", L"", buf, 512, ini.c_str());
    cfg.defaultTsplPrinter = wideToUtf8(buf);

    memset(buf, 0, sizeof(buf));
    GetPrivateProfileStringW(L"Bridge", L"AuthToken", L"", buf, 512, ini.c_str());
    cfg.authToken = wideToUtf8(buf);

    memset(buf, 0, sizeof(buf));
    GetPrivateProfileStringW(L"Bridge", L"ShopCode", L"almizan_shop", buf, 512, ini.c_str());
    cfg.shopCode = wideToUtf8(buf);
    if (cfg.shopCode.empty()) cfg.shopCode = "almizan_shop";

    cfg.autoOpenApp = (GetPrivateProfileIntW(L"Bridge", L"AutoOpenApp", 1, ini.c_str()) != 0);

    // Smart auto-selection preferring real physical A4 printers over Fax / XPS / Thermal
    auto printers = listWindowsPrinters();
    std::string winDef = getDefaultWindowsPrinter();
    cfg.defaultA4Printer = selectBestA4Printer(cfg.defaultA4Printer, "", winDef, printers);

    if (cfg.defaultTsplPrinter.empty()) {
        for (const auto& p : printers) {
            if (isThermalLabelPrinter(p)) {
                cfg.defaultTsplPrinter = p;
                break;
            }
        }
        if (cfg.defaultTsplPrinter.empty()) {
            cfg.defaultTsplPrinter = cfg.defaultA4Printer;
        }
    }
    return cfg;
}

bool saveBridgeConfig(const BridgeConfig& cfg) {
    std::wstring ini = getConfigIniPath();
    std::wstring portStr = std::to_wstring(cfg.port);
    bool ok = true;
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"Port", portStr.c_str(), ini.c_str()) != 0);
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"DefaultA4Printer", utf8ToWide(cfg.defaultA4Printer).c_str(), ini.c_str()) != 0);
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"DefaultTsplPrinter", utf8ToWide(cfg.defaultTsplPrinter).c_str(), ini.c_str()) != 0);
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"AuthToken", utf8ToWide(cfg.authToken).c_str(), ini.c_str()) != 0);
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"ShopCode", utf8ToWide(cfg.shopCode.empty() ? "almizan_shop" : cfg.shopCode).c_str(), ini.c_str()) != 0);
    ok = ok && (WritePrivateProfileStringW(L"Bridge", L"AutoOpenApp", cfg.autoOpenApp ? L"1" : L"0", ini.c_str()) != 0);
    return ok;
}

bool isAutoStartEnabled() {
    HKEY hKey = nullptr;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, L"Software\\Microsoft\\Windows\\CurrentVersion\\Run", 0, KEY_READ, &hKey) != ERROR_SUCCESS) {
        return false;
    }
    DWORD type = 0;
    DWORD size = 0;
    LONG res = RegQueryValueExW(hKey, L"AlMizanPrintBridge", nullptr, &type, nullptr, &size);
    RegCloseKey(hKey);
    return res == ERROR_SUCCESS && size > 0;
}

bool setAutoStartEnabled(bool enable) {
    HKEY hKey = nullptr;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, L"Software\\Microsoft\\Windows\\CurrentVersion\\Run", 0, KEY_WRITE, &hKey) != ERROR_SUCCESS) {
        return false;
    }
    LONG res = ERROR_SUCCESS;
    if (enable) {
        wchar_t exePath[MAX_PATH] = {0};
        GetModuleFileNameW(nullptr, exePath, MAX_PATH);
        std::wstring cmd = L"\"" + std::wstring(exePath) + L"\" --minimized";
        res = RegSetValueExW(
            hKey,
            L"AlMizanPrintBridge",
            0,
            REG_SZ,
            reinterpret_cast<const BYTE*>(cmd.c_str()),
            static_cast<DWORD>((cmd.size() + 1) * sizeof(wchar_t))
        );
    } else {
        res = RegDeleteValueW(hKey, L"AlMizanPrintBridge");
        if (res == ERROR_FILE_NOT_FOUND) res = ERROR_SUCCESS;
    }
    RegCloseKey(hKey);
    return res == ERROR_SUCCESS;
}

static std::string resolveTsplPrinterName(const std::string& requested) {
    auto installed = listWindowsPrinters();
    if (!requested.empty()) {
        for (const auto& p : installed) {
            if (p == requested) return p;
        }
        for (const auto& p : installed) {
            if (p.size() == requested.size() && _stricmp(p.c_str(), requested.c_str()) == 0) return p;
        }
    }
    for (const auto& p : installed) {
        if (isThermalLabelPrinter(p)) return p;
    }
    if (!requested.empty()) return requested;
    return getDefaultWindowsPrinter();
}

static std::string resolveA4PrinterName(const std::string& requested) {
    auto installed = listWindowsPrinters();
    std::string winDef = getDefaultWindowsPrinter();
    BridgeConfig saved = loadBridgeConfig();
    return selectBestA4Printer(requested, saved.defaultA4Printer, winDef, installed);
}

/**
 * Inspects the Windows 7 print queue before printing:
 * - Automatically clears "Work Offline" (استخدام الطابعة دون اتصال) and resumes "Paused" queues if permitted
 * - Purges old dead jobs stuck in JOB_STATUS_ERROR / JOB_STATUS_BLOCKED_DEVQ that block USB laser queues
 * - Reports clear Arabic hardware warnings (Paper Out, Paper Jam, Door Open, Offline)
 */
static void healAndInspectPrinterQueue(
    const std::wstring& printerW,
    bool purgeAllJobs,
    int& outClearedJobs,
    bool& outResumedOrOnline,
    std::string& outHardwareWarning
) {
    outClearedJobs = 0;
    outResumedOrOnline = false;
    outHardwareWarning.clear();

    HANDLE hPrinter = nullptr;
    PRINTER_DEFAULTSW pd{};
    pd.DesiredAccess = PRINTER_ALL_ACCESS;
    bool hasManageAccess = (OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, &pd) != 0);
    if (!hasManageAccess) {
        OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, nullptr);
    }
    if (!hPrinter) return;

    DWORD needed = 0;
    GetPrinterW(hPrinter, 2, nullptr, 0, &needed);
    if (needed > 0) {
        std::vector<uint8_t> infoBuf(needed, 0);
        if (GetPrinterW(hPrinter, 2, infoBuf.data(), needed, &needed)) {
            auto* pInfo = reinterpret_cast<PRINTER_INFO_2W*>(infoBuf.data());
            if (hasManageAccess) {
                if ((pInfo->Attributes & PRINTER_ATTRIBUTE_WORK_OFFLINE) != 0) {
                    pInfo->Attributes &= ~static_cast<DWORD>(PRINTER_ATTRIBUTE_WORK_OFFLINE);
                    if (SetPrinterW(hPrinter, 2, infoBuf.data(), 0)) {
                        outResumedOrOnline = true;
                    }
                }
                if ((pInfo->Status & PRINTER_STATUS_PAUSED) != 0) {
                    if (SetPrinterW(hPrinter, 0, nullptr, PRINTER_CONTROL_RESUME)) {
                        outResumedOrOnline = true;
                    }
                }
            }
            DWORD st = pInfo->Status;
            if ((st & PRINTER_STATUS_PAPER_OUT) != 0) {
                outHardwareWarning = "نفد الورق من الطابعة";
            } else if ((st & PRINTER_STATUS_PAPER_JAM) != 0) {
                outHardwareWarning = "يوجد انحشار ورق داخل الطابعة";
            } else if ((st & PRINTER_STATUS_DOOR_OPEN) != 0) {
                outHardwareWarning = "غطاء الطابعة مفتوح";
            } else if ((st & PRINTER_STATUS_OFFLINE) != 0 || (pInfo->Attributes & PRINTER_ATTRIBUTE_WORK_OFFLINE) != 0) {
                outHardwareWarning = "الطابعة في وضع غير متصل (Offline) في ويندوز — تحقق من كابل USB أو الطاقة";
            }
        }
    }

    // Delete dead/errored jobs blocking the queue (or all jobs when purgeAllJobs == true)
    DWORD jobsNeeded = 0;
    DWORD jobsReturned = 0;
    EnumJobsW(hPrinter, 0, 64, 1, nullptr, 0, &jobsNeeded, &jobsReturned);
    if (jobsNeeded > 0) {
        std::vector<uint8_t> jobsBuf(jobsNeeded, 0);
        if (EnumJobsW(hPrinter, 0, 64, 1, jobsBuf.data(), jobsNeeded, &jobsNeeded, &jobsReturned)) {
            auto* jobs = reinterpret_cast<JOB_INFO_1W*>(jobsBuf.data());
            for (DWORD i = 0; i < jobsReturned; ++i) {
                DWORD jst = jobs[i].Status;
                bool isStuckError = (jst & (JOB_STATUS_ERROR | JOB_STATUS_BLOCKED_DEVQ)) != 0;
                if (purgeAllJobs || isStuckError) {
                    if (SetJobW(hPrinter, jobs[i].JobId, 0, nullptr, JOB_CONTROL_DELETE)) {
                        ++outClearedJobs;
                    }
                }
            }
        }
    }

    if (purgeAllJobs && hasManageAccess) {
        SetPrinterW(hPrinter, 0, nullptr, PRINTER_CONTROL_RESUME);
    }

    ClosePrinter(hPrinter);
}

bool resetPrinterQueue(
    const std::string& printerNameUtf8,
    std::string& outMessage
) {
    std::string target = resolveA4PrinterName(printerNameUtf8);
    if (target.empty()) {
        outMessage = "لم يتم العثور على أي طابعة مثبتة في ويندوز";
        return false;
    }
    int cleared = 0;
    bool resumed = false;
    std::string hwWarn;
    healAndInspectPrinterQueue(utf8ToWide(target), true, cleared, resumed, hwWarn);

    std::ostringstream msg;
    msg << "تم فحص وتنشيط الطابعة (" << target << ") — حُذفت " << cleared << " مهام عالقة";
    if (resumed) msg << " وتم إلغاء الإيقاف المؤقت/وضع عدم الاتصال";
    if (!hwWarn.empty()) msg << " | تنبيه من ويندوز: " << hwWarn;
    else msg << " ✓";
    outMessage = msg.str();
    return true;
}

bool printRawTsplBytes(
    const std::string& printerNameUtf8,
    const std::string& docTitleUtf8,
    const std::vector<uint8_t>& rawBytes,
    std::string& outError
) {
    if (rawBytes.empty()) {
        outError = "بيانات ملصق TSPL فارغة";
        return false;
    }
    std::string target = resolveTsplPrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لم يتم تحديد طابعة باركود ولا توجد طابعة افتراضية في ويندوز";
        return false;
    }

    std::wstring printerW = utf8ToWide(target);
    int cleared = 0;
    bool resumed = false;
    std::string hwWarn;
    healAndInspectPrinterQueue(printerW, false, cleared, resumed, hwWarn);

    std::wstring titleW = utf8ToWide(docTitleUtf8.empty() ? "AlMizan TSPL Label" : docTitleUtf8);
    std::wstring rawTypeW = L"RAW";

    HANDLE hPrinter = nullptr;
    if (!OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, nullptr)) {
        outError = "تعذر فتح طابعة TSPL: " + target + " (رمز الخطأ " + std::to_string(GetLastError()) + ")";
        return false;
    }

    DOC_INFO_1W docInfo{};
    docInfo.pDocName = const_cast<LPWSTR>(titleW.c_str());
    docInfo.pOutputFile = nullptr;
    docInfo.pDatatype = const_cast<LPWSTR>(rawTypeW.c_str());

    DWORD jobId = StartDocPrinterW(hPrinter, 1, reinterpret_cast<LPBYTE>(&docInfo));
    if (jobId == 0) {
        outError = "فشل StartDocPrinterW (رمز الخطأ " + std::to_string(GetLastError()) + ")";
        ClosePrinter(hPrinter);
        return false;
    }

    bool ok = true;
    if (!StartPagePrinter(hPrinter)) {
        outError = "فشل StartPagePrinter (رمز الخطأ " + std::to_string(GetLastError()) + ")";
        ok = false;
    } else {
        size_t offset = 0;
        while (offset < rawBytes.size()) {
            DWORD chunk = static_cast<DWORD>(std::min<size_t>(rawBytes.size() - offset, 65536));
            DWORD written = 0;
            if (!WritePrinter(hPrinter, const_cast<uint8_t*>(rawBytes.data() + offset), chunk, &written) || written == 0) {
                outError = "فشل إرسال البيانات عبر WritePrinter (رمز الخطأ " + std::to_string(GetLastError()) + ")";
                ok = false;
                break;
            }
            offset += written;
        }
        EndPagePrinter(hPrinter);
    }

    EndDocPrinter(hPrinter);
    ClosePrinter(hPrinter);
    return ok;
}

static std::wstring getExeDirectory() {
    wchar_t exePath[MAX_PATH] = {0};
    GetModuleFileNameW(nullptr, exePath, MAX_PATH);
    std::wstring path(exePath);
    size_t slash = path.find_last_of(L"\\/");
    if (slash != std::wstring::npos) return path.substr(0, slash + 1);
    return L"";
}

bool saveArchivedPdf(
    const std::string& docTitleUtf8,
    const std::vector<uint8_t>& pdfBytes,
    std::string& outSavedPathUtf8
) {
    if (pdfBytes.empty()) return false;
    std::wstring dir = getExeDirectory() + L"printed_pdfs";
    CreateDirectoryW(dir.c_str(), nullptr);

    std::string safe;
    for (unsigned char c : docTitleUtf8) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
            safe.push_back(static_cast<char>(c));
        } else if (c == ' ') {
            safe.push_back('_');
        }
    }
    if (safe.empty()) safe = "AlMizan_Invoice";
    if (safe.size() > 48) safe.resize(48);

    SYSTEMTIME st{};
    GetLocalTime(&st);
    char ts[32];
    snprintf(ts, sizeof(ts), "_%04d%02d%02d_%02d%02d%02d.pdf", st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond);
    std::wstring fullPath = dir + L"\\" + utf8ToWide(safe + ts);

    HANDLE hf = CreateFileW(fullPath.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (hf == INVALID_HANDLE_VALUE) return false;
    DWORD written = 0;
    BOOL ok = WriteFile(hf, pdfBytes.data(), static_cast<DWORD>(pdfBytes.size()), &written, nullptr);
    CloseHandle(hf);
    if (!ok || written != pdfBytes.size()) return false;
    outSavedPathUtf8 = wideToUtf8(fullPath);
    return true;
}

static bool driverAdvertisesResolution(const std::wstring& printerW, int dpi) {
    if (dpi <= 0) return false;
    DWORD pairs = DeviceCapabilitiesW(printerW.c_str(), nullptr, DC_ENUMRESOLUTIONS, nullptr, nullptr);
    if (pairs == 0 || pairs == static_cast<DWORD>(-1) || pairs > 256) return false;
    std::vector<LONG> resList(static_cast<size_t>(pairs) * 2, 0);
    DWORD got = DeviceCapabilitiesW(printerW.c_str(), nullptr, DC_ENUMRESOLUTIONS, reinterpret_cast<LPWSTR>(resList.data()), nullptr);
    if (got == 0 || got == static_cast<DWORD>(-1)) return false;
    for (DWORD i = 0; i < got; ++i) {
        LONG rx = resList[i * 2];
        LONG ry = resList[i * 2 + 1];
        if (rx == dpi && ry == dpi) return true;
    }
    return false;
}

/**
 * Opens an A4 printer HDC and starts the print job using a 2-tier driver-safe strategy:
 * Tier 1: Separate input/output DEVMODEW buffers (never aliasing pDevModeInput == pDevModeOutput!)
 *         modifying ONLY driver-supported fields (never forcing DM_COLOR on B&W-only laser drivers
 *         or unadvertised DPI values that corrupt private CAPT/ZJS driver extra bytes).
 * Tier 2: Automatic fallback to CreateDCW(..., nullptr) (100% untouched native Windows driver defaults)
 *         if the driver rejects custom DEVMODEW in either CreateDCW or StartDocW!
 */
static HDC openA4PrinterJobDC(
    const std::wstring& printerW,
    bool monochrome,
    int requestedDpi,
    std::vector<uint8_t>& outDevModeBuf,
    DWORD& outWinErr
) {
    outWinErr = 0;
    DOCINFOW di{};
    di.cbSize = sizeof(DOCINFOW);
    // Pure ASCII job title guarantees 100% compatibility with legacy 32-bit GDI/CAPT/ZJS spoolers
    di.lpszDocName = L"AlMizan A4 Invoice";

    HANDLE hPrinter = nullptr;
    DEVMODEW* validatedDevMode = nullptr;
    if (OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, nullptr)) {
        LONG dmSize = DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), nullptr, nullptr, 0);
        if (dmSize >= static_cast<LONG>(sizeof(DEVMODEW))) {
            std::vector<uint8_t> inBuf(static_cast<size_t>(dmSize), 0);
            outDevModeBuf.assign(static_cast<size_t>(dmSize), 0);
            auto* inDm = reinterpret_cast<DEVMODEW*>(inBuf.data());
            auto* outDm = reinterpret_cast<DEVMODEW*>(outDevModeBuf.data());

            if (DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), inDm, nullptr, DM_OUT_BUFFER) == IDOK) {
                DWORD origFields = inDm->dmFields;
                if ((origFields & DM_PAPERSIZE) != 0) {
                    inDm->dmPaperSize = DMPAPER_A4;
                }
                if ((origFields & DM_ORIENTATION) != 0) {
                    inDm->dmOrientation = DMORIENT_PORTRAIT;
                }
                // Only touch dmColor if the driver natively exposes DM_COLOR (color printers)
                if ((origFields & DM_COLOR) != 0) {
                    inDm->dmColor = monochrome ? DMCOLOR_MONOCHROME : DMCOLOR_COLOR;
                }
                // Only set explicit numeric DPI if the driver explicitly advertises that exact pair
                if (requestedDpi >= 150 && requestedDpi <= 1200 && driverAdvertisesResolution(printerW, requestedDpi)) {
                    inDm->dmFields |= DM_PRINTQUALITY | DM_YRESOLUTION;
                    inDm->dmPrintQuality = static_cast<short>(requestedDpi);
                    inDm->dmYResolution = static_cast<short>(requestedDpi);
                }

                if (DocumentPropertiesW(
                        nullptr,
                        hPrinter,
                        const_cast<LPWSTR>(printerW.c_str()),
                        outDm,
                        inDm,
                        DM_IN_BUFFER | DM_OUT_BUFFER
                    ) == IDOK) {
                    validatedDevMode = outDm;
                }
            }
        }
        ClosePrinter(hPrinter);
    }

    // Tier 1: Try validated DEVMODEW
    if (validatedDevMode != nullptr) {
        HDC hdc = CreateDCW(L"WINSPOOL", printerW.c_str(), nullptr, validatedDevMode);
        if (hdc != nullptr) {
            if (StartDocW(hdc, &di) > 0) {
                return hdc;
            }
            outWinErr = GetLastError();
            DeleteDC(hdc);
        } else {
            outWinErr = GetLastError();
        }
    }

    // Tier 2: Untouched native Windows driver defaults (nullptr DEVMODE)
    outDevModeBuf.clear();
    HDC fallbackHdc = CreateDCW(L"WINSPOOL", printerW.c_str(), nullptr, nullptr);
    if (!fallbackHdc) {
        outWinErr = GetLastError();
        return nullptr;
    }
    if (StartDocW(fallbackHdc, &di) <= 0) {
        outWinErr = GetLastError();
        DeleteDC(fallbackHdc);
        return nullptr;
    }
    return fallbackHdc;
}

/**
 * Renders a decoded GDI+ Bitmap into an explicit destination rectangle (offsetX, offsetY, drawW, drawH)
 * on the printer HDC using pure Win32 GDI bottom-up banded StretchDIBits
 * (256 scanlines per band, ~1.2 MB peak RAM even at 600 DPI 4960x7016, ZERO alpha channel, ZERO GDI+ EMF bloat).
 * Compatible with 100% of Windows 7 32-bit GDI, PCL, PostScript, Canon CAPT, HP ZJS, and Brother laser drivers.
 */
static bool renderBitmapBandedGdiRect(
    HDC hdc,
    Gdiplus::Bitmap* bmp,
    int offsetX,
    int offsetY,
    int drawW,
    int drawH,
    bool monochrome,
    std::string& outError
) {
    const int imgW = static_cast<int>(bmp->GetWidth());
    const int imgH = static_cast<int>(bmp->GetHeight());
    if (imgW <= 0 || imgH <= 0 || drawW <= 0 || drawH <= 0) {
        outError = "أبعاد صفحة الطباعة غير صالحة";
        return false;
    }

    SetStretchBltMode(hdc, HALFTONE);
    SetBrushOrgEx(hdc, 0, 0, nullptr);

    // Prepare reusable BITMAPINFO (8-bit 256-gray palette for B&W laser, 24-bit BGR for color)
    std::vector<uint8_t> bmiStorage(sizeof(BITMAPINFOHEADER) + (monochrome ? 256 * sizeof(RGBQUAD) : 0), 0);
    auto* bmi = reinterpret_cast<BITMAPINFO*>(bmiStorage.data());
    bmi->bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bmi->bmiHeader.biWidth = imgW;
    bmi->bmiHeader.biPlanes = 1;
    bmi->bmiHeader.biBitCount = monochrome ? 8 : 24;
    bmi->bmiHeader.biCompression = BI_RGB;
    if (monochrome) {
        bmi->bmiHeader.biClrUsed = 256;
        for (int c = 0; c < 256; ++c) {
            bmi->bmiColors[c].rgbBlue = static_cast<BYTE>(c);
            bmi->bmiColors[c].rgbGreen = static_cast<BYTE>(c);
            bmi->bmiColors[c].rgbRed = static_cast<BYTE>(c);
            bmi->bmiColors[c].rgbReserved = 0;
        }
    }

    constexpr int BAND_ROWS = 256;
    const size_t dstStride = monochrome
        ? ((static_cast<size_t>(imgW) + 3u) & ~static_cast<size_t>(3u))
        : ((static_cast<size_t>(imgW) * 3u + 3u) & ~static_cast<size_t>(3u));
    std::vector<uint8_t> dibBuf(dstStride * BAND_ROWS, 0xFF);

    for (int srcY = 0; srcY < imgH; srcY += BAND_ROWS) {
        const int bandH = std::min(BAND_ROWS, imgH - srcY);
        Gdiplus::Rect lockRect(0, srcY, imgW, bandH);
        Gdiplus::BitmapData bd{};
        if (bmp->LockBits(&lockRect, Gdiplus::ImageLockModeRead, PixelFormat24bppRGB, &bd) != Gdiplus::Ok) {
            outError = "فشل قراءة بكسلات الصفحة للطباعة (LockBits)";
            return false;
        }

        // Convert into standard Win32 bottom-up DIB (row 0 in dibBuf = bottom row of band)
        for (int r = 0; r < bandH; ++r) {
            const auto* srcRow = static_cast<const uint8_t*>(bd.Scan0) + static_cast<intptr_t>(r) * bd.Stride;
            uint8_t* dstRow = dibBuf.data() + static_cast<size_t>(bandH - 1 - r) * dstStride;
            if (monochrome) {
                for (int x = 0; x < imgW; ++x) {
                    const uint8_t b = srcRow[x * 3 + 0];
                    const uint8_t g = srcRow[x * 3 + 1];
                    const uint8_t red = srcRow[x * 3 + 2];
                    int lum = (static_cast<int>(red) * 77 + static_cast<int>(g) * 150 + static_cast<int>(b) * 29) >> 8;
                    // Clamp near-white paper background to pure 255 (zero background toner) and dark ink to pure 0
                    if (lum >= 246) lum = 255;
                    else if (lum <= 28) lum = 0;
                    dstRow[x] = static_cast<uint8_t>(lum);
                }
            } else {
                memcpy(dstRow, srcRow, static_cast<size_t>(imgW) * 3u);
            }
        }
        bmp->UnlockBits(&bd);

        const int dstY0 = offsetY + static_cast<int>((static_cast<int64_t>(srcY) * drawH + imgH / 2) / imgH);
        const int dstY1 = offsetY + static_cast<int>((static_cast<int64_t>(srcY + bandH) * drawH + imgH / 2) / imgH);
        const int dstBandH = dstY1 - dstY0;
        if (dstBandH <= 0) continue;

        bmi->bmiHeader.biHeight = bandH; // Positive = standard bottom-up DIB (100% universal driver support)
        bmi->bmiHeader.biSizeImage = static_cast<DWORD>(dstStride * static_cast<size_t>(bandH));

        int res = StretchDIBits(
            hdc,
            offsetX,
            dstY0,
            drawW,
            dstBandH,
            0,
            0,
            imgW,
            bandH,
            dibBuf.data(),
            bmi,
            DIB_RGB_COLORS,
            SRCCOPY
        );
        if (res == static_cast<int>(GDI_ERROR) || res <= 0) {
            outError = "رفض تعريف الطابعة شريط الطباعة GDI StretchDIBits (خطأ " + std::to_string(GetLastError()) + ")";
            return false;
        }
    }
    return true;
}

static bool renderBitmapBandedGdi(
    HDC hdc,
    Gdiplus::Bitmap* bmp,
    int pageW,
    int pageH,
    bool monochrome,
    std::string& outError
) {
    const int imgW = static_cast<int>(bmp->GetWidth());
    const int imgH = static_cast<int>(bmp->GetHeight());
    if (imgW <= 0 || imgH <= 0 || pageW <= 0 || pageH <= 0) {
        outError = "أبعاد صفحة الطباعة غير صالحة";
        return false;
    }
    const double scale = std::min(static_cast<double>(pageW) / imgW, static_cast<double>(pageH) / imgH);
    const int drawW = std::max(1, static_cast<int>(imgW * scale + 0.5));
    const int drawH = std::max(1, static_cast<int>(imgH * scale + 0.5));
    const int offsetX = (pageW - drawW) / 2;
    const int offsetY = (pageH - drawH) / 2;
    return renderBitmapBandedGdiRect(hdc, bmp, offsetX, offsetY, drawW, drawH, monochrome, outError);
}

bool printA4PngPages(
    const std::string& printerNameUtf8,
    const std::string& /*docTitleUtf8*/,
    const std::vector<std::vector<uint8_t>>& pngPages,
    int copies,
    bool monochrome,
    int requestedDpi,
    std::string& outError
) {
    if (pngPages.empty()) {
        outError = "لا توجد صفحات للطباعة";
        return false;
    }
    std::string target = resolveA4PrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لم يتم العثور على طابعة A4 مثبتة على ويندوز 7";
        return false;
    }

    std::wstring printerW = utf8ToWide(target);
    int clearedJobs = 0;
    bool resumed = false;
    std::string hwWarning;
    healAndInspectPrinterQueue(printerW, false, clearedJobs, resumed, hwWarning);

    int safeCopies = std::max(1, std::min(copies, 20));
    int safeDpi = (requestedDpi <= 0) ? 0 : std::max(150, std::min(requestedDpi, 1200));

    std::vector<uint8_t> dmBuf;
    DWORD winErr = 0;
    HDC hdc = openA4PrinterJobDC(printerW, monochrome, safeDpi, dmBuf, winErr);
    if (!hdc) {
        outError = "تعذر بدء مهمة الطباعة على الطابعة (" + target + ") رمز الخطأ " + std::to_string(winErr);
        if (!hwWarning.empty()) outError += " — " + hwWarning;
        return false;
    }

    int pageW = GetDeviceCaps(hdc, HORZRES);
    int pageH = GetDeviceCaps(hdc, VERTRES);
    bool allOk = true;
    int printedPages = 0;

    for (int copy = 0; copy < safeCopies && allOk; ++copy) {
        for (size_t idx = 0; idx < pngPages.size() && allOk; ++idx) {
            const auto& bytes = pngPages[idx];
            if (bytes.empty()) continue;

            HGLOBAL hMem = GlobalAlloc(GMEM_MOVEABLE, bytes.size());
            if (!hMem) {
                outError = "نفاد الذاكرة أثناء تجهيز صفحة A4";
                allOk = false;
                break;
            }
            void* pMem = GlobalLock(hMem);
            memcpy(pMem, bytes.data(), bytes.size());
            GlobalUnlock(hMem);

            IStream* pStream = nullptr;
            if (FAILED(CreateStreamOnHGlobal(hMem, TRUE, &pStream)) || !pStream) {
                GlobalFree(hMem);
                outError = "فشل إنشاء مجرى الصورة (IStream)";
                allOk = false;
                break;
            }

            Gdiplus::Bitmap* bmp = Gdiplus::Bitmap::FromStream(pStream);
            if (!bmp || bmp->GetLastStatus() != Gdiplus::Ok) {
                delete bmp;
                pStream->Release();
                outError = "فشل فك تشفير صورة الصفحة PNG رقم " + std::to_string(idx + 1);
                allOk = false;
                break;
            }

            if (StartPage(hdc) <= 0) {
                DWORD errCode = GetLastError();
                delete bmp;
                pStream->Release();
                outError = "فشل StartPage على الطابعة (" + target + ") خطأ " + std::to_string(errCode);
                if (!hwWarning.empty()) outError += " — " + hwWarning;
                allOk = false;
                break;
            }

            bool pageDrawn = renderBitmapBandedGdi(hdc, bmp, pageW, pageH, monochrome, outError);
            delete bmp;
            pStream->Release();

            if (!pageDrawn) {
                allOk = false;
                break;
            }

            if (EndPage(hdc) <= 0) {
                outError = "فشل EndPage أثناء إرسال الصفحة إلى الطابعة (" + target + ") خطأ " + std::to_string(GetLastError());
                if (!hwWarning.empty()) outError += " — " + hwWarning;
                allOk = false;
                break;
            }
            ++printedPages;
        }
    }

    if (allOk && printedPages == 0) {
        outError = "بيانات صفحات الفاتورة المستلمة فارغة";
        allOk = false;
    }

    if (allOk) {
        if (EndDoc(hdc) <= 0) {
            outError = "فشل إنهاء المهمة في طابور طباعة ويندوز (EndDoc خطأ " + std::to_string(GetLastError()) + ")";
            if (!hwWarning.empty()) outError += " — " + hwWarning;
            allOk = false;
        }
    } else {
        AbortDoc(hdc);
    }
    DeleteDC(hdc);
    return allOk;
}

bool printTestA4Page(
    const std::string& printerNameUtf8,
    const std::string& bridgeUrlUtf8,
    std::string& outError
) {
    std::string target = resolveA4PrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لا توجد طابعة A4 محددة";
        return false;
    }
    std::wstring printerW = utf8ToWide(target);
    int cleared = 0;
    bool resumed = false;
    std::string hwWarn;
    healAndInspectPrinterQueue(printerW, false, cleared, resumed, hwWarn);

    std::vector<uint8_t> dmBuf;
    DWORD winErr = 0;
    HDC hdc = openA4PrinterJobDC(printerW, true, 0, dmBuf, winErr);
    if (!hdc) {
        outError = "تعذر فتح طابعة A4 (" + target + ") خطأ " + std::to_string(winErr);
        if (!hwWarn.empty()) outError += " — " + hwWarn;
        return false;
    }

    if (StartPage(hdc) <= 0) {
        AbortDoc(hdc);
        DeleteDC(hdc);
        outError = "فشل StartPage لصفحة الاختبار";
        return false;
    }

    int pageW = GetDeviceCaps(hdc, HORZRES);
    int pageH = GetDeviceCaps(hdc, VERTRES);
    int dpiY = GetDeviceCaps(hdc, LOGPIXELSY);
    if (dpiY <= 0) dpiY = 300;
    float s = static_cast<float>(dpiY) / 96.0f;

    {
        Gdiplus::Graphics g(hdc);
        g.SetPageUnit(Gdiplus::UnitPixel);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintAntiAlias);

        Gdiplus::SolidBrush bannerBrush(Gdiplus::Color(255, 11, 79, 74));
        Gdiplus::SolidBrush goldBrush(Gdiplus::Color(255, 217, 119, 6));
        Gdiplus::SolidBrush whiteBrush(Gdiplus::Color(255, 255, 255, 255));
        Gdiplus::SolidBrush darkBrush(Gdiplus::Color(255, 15, 23, 42));
        Gdiplus::Pen borderPen(Gdiplus::Color(255, 11, 79, 74), 2.0f * s);

        int margin = static_cast<int>(48 * s);
        int bannerH = static_cast<int>(100 * s);
        g.FillRectangle(&bannerBrush, margin, margin, pageW - margin * 2, bannerH);
        g.FillRectangle(&goldBrush, margin, margin + bannerH, pageW - margin * 2, static_cast<int>(6 * s));

        Gdiplus::FontFamily family(L"Tahoma");
        Gdiplus::Font titleFont(&family, 20.0f * s, Gdiplus::FontStyleBold, Gdiplus::UnitPixel);
        Gdiplus::Font bodyFont(&family, 14.0f * s, Gdiplus::FontStyleRegular, Gdiplus::UnitPixel);
        Gdiplus::StringFormat rtlFmt;
        rtlFmt.SetFormatFlags(Gdiplus::StringFormatFlagsDirectionRightToLeft);

        Gdiplus::RectF titleRect(static_cast<float>(margin + 16 * s), static_cast<float>(margin + 28 * s), static_cast<float>(pageW - margin * 2 - 32 * s), static_cast<float>(50 * s));
        g.DrawString(L"اختبار جسر طباعة نظام الميزان v1.7.2 (A4 - Windows 7 32-bit)", -1, &titleFont, titleRect, &rtlFmt, &whiteBrush);

        int boxY = margin + bannerH + static_cast<int>(36 * s);
        g.DrawRectangle(&borderPen, margin, boxY, pageW - margin * 2, static_cast<int>(210 * s));

        std::wstring info =
            L"تمت الطباعة بنجاح عبر محرك GDI المحسّن لجسر ويندوز 7 (v1.7.2)!\n\n"
            L"الطابعة المختارة: " + printerW + L"\n"
            L"عنوان الشبكة للربط مع تطبيق الأندرويد: " + utf8ToWide(bridgeUrlUtf8) + L"\n"
            L"محرك الأشرطة 8-bit/24-bit DIB جاهز لطباعة فواتير A4 العربية بدقة ليزر 600 DPI وملصقات بالمنتصف 100%.";

        Gdiplus::RectF bodyRect(static_cast<float>(margin + 20 * s), static_cast<float>(boxY + 24 * s), static_cast<float>(pageW - margin * 2 - 40 * s), static_cast<float>(170 * s));
        g.DrawString(info.c_str(), -1, &bodyFont, bodyRect, &rtlFmt, &darkBrush);

        Gdiplus::RectF footRect(static_cast<float>(margin), static_cast<float>(pageH - margin - 30 * s), static_cast<float>(pageW - margin * 2), static_cast<float>(30 * s));
        g.DrawString(L"Al-Mizan Accounting ERP — Windows 7 32-bit Native GDI Print & Sync Bridge v1.7.2", -1, &bodyFont, footRect, nullptr, &darkBrush);
    }

    if (EndPage(hdc) <= 0 || EndDoc(hdc) <= 0) {
        outError = "فشل إنهاء صفحة الاختبار في طابور الطباعة";
        DeleteDC(hdc);
        return false;
    }
    DeleteDC(hdc);
    return true;
}

static HDC openLabelPrinterJobDC(
    const std::wstring& printerW,
    int widthMm,
    int heightMm,
    int requestedDpi,
    std::vector<uint8_t>& outDevModeBuf,
    DWORD& outWinErr
) {
    outWinErr = 0;
    DOCINFOW di{};
    di.cbSize = sizeof(DOCINFOW);
    di.lpszDocName = L"AlMizan Vector Label";

    HANDLE hPrinter = nullptr;
    DEVMODEW* validatedDevMode = nullptr;
    if (OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, nullptr)) {
        LONG dmSize = DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), nullptr, nullptr, 0);
        if (dmSize >= static_cast<LONG>(sizeof(DEVMODEW))) {
            std::vector<uint8_t> inBuf(static_cast<size_t>(dmSize), 0);
            outDevModeBuf.assign(static_cast<size_t>(dmSize), 0);
            auto* inDm = reinterpret_cast<DEVMODEW*>(inBuf.data());
            auto* outDm = reinterpret_cast<DEVMODEW*>(outDevModeBuf.data());

            if (DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), inDm, nullptr, DM_OUT_BUFFER) == IDOK) {
                DWORD origFields = inDm->dmFields;
                int safeW = std::max(20, std::min(widthMm, 120));
                int safeH = std::max(15, std::min(heightMm, 120));
                // Do NOT force DMORIENT_PORTRAIT on custom thermal media (widthMm > heightMm causes rotation/shift on some drivers!)
                if ((origFields & (DM_PAPERWIDTH | DM_PAPERLENGTH)) != 0) {
                    inDm->dmFields |= DM_PAPERSIZE | DM_PAPERWIDTH | DM_PAPERLENGTH;
                    inDm->dmPaperSize = DMPAPER_USER;
                    inDm->dmPaperWidth = static_cast<short>(safeW * 10);   // tenths of mm
                    inDm->dmPaperLength = static_cast<short>(safeH * 10);  // tenths of mm
                }
                if ((origFields & DM_COLOR) != 0) {
                    inDm->dmColor = DMCOLOR_MONOCHROME;
                }
                if (requestedDpi >= 150 && requestedDpi <= 1200 && driverAdvertisesResolution(printerW, requestedDpi)) {
                    inDm->dmFields |= DM_PRINTQUALITY | DM_YRESOLUTION;
                    inDm->dmPrintQuality = static_cast<short>(requestedDpi);
                    inDm->dmYResolution = static_cast<short>(requestedDpi);
                }

                if (DocumentPropertiesW(
                        nullptr,
                        hPrinter,
                        const_cast<LPWSTR>(printerW.c_str()),
                        outDm,
                        inDm,
                        DM_IN_BUFFER | DM_OUT_BUFFER
                    ) == IDOK) {
                    validatedDevMode = outDm;
                }
            }
        }
        ClosePrinter(hPrinter);
    }

    if (validatedDevMode != nullptr) {
        HDC hdc = CreateDCW(L"WINSPOOL", printerW.c_str(), nullptr, validatedDevMode);
        if (hdc != nullptr) {
            if (StartDocW(hdc, &di) > 0) {
                return hdc;
            }
            outWinErr = GetLastError();
            DeleteDC(hdc);
        } else {
            outWinErr = GetLastError();
        }
    }

    outDevModeBuf.clear();
    HDC fallbackHdc = CreateDCW(L"WINSPOOL", printerW.c_str(), nullptr, nullptr);
    if (!fallbackHdc) {
        outWinErr = GetLastError();
        return nullptr;
    }
    if (StartDocW(fallbackHdc, &di) <= 0) {
        outWinErr = GetLastError();
        DeleteDC(fallbackHdc);
        return nullptr;
    }
    return fallbackHdc;
}

bool printVectorLabelPages(
    const std::string& printerNameUtf8,
    const std::string& /*docTitleUtf8*/,
    const std::vector<std::vector<uint8_t>>& pngPages,
    int widthMm,
    int heightMm,
    int copies,
    int requestedDpi,
    std::string& outError
) {
    if (pngPages.empty()) {
        outError = "لا توجد صفحات ملصق للطباعة";
        return false;
    }
    std::string target = resolveTsplPrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لم يتم تحديد طابعة الملصقات الحرارية في ويندوز";
        return false;
    }

    std::wstring printerW = utf8ToWide(target);
    int cleared = 0;
    bool resumed = false;
    std::string hwWarn;
    healAndInspectPrinterQueue(printerW, false, cleared, resumed, hwWarn);

    int safeCopies = std::max(1, std::min(copies, 200));
    int safeWmm = std::max(20, std::min(widthMm, 120));
    int safeHmm = std::max(15, std::min(heightMm, 120));
    std::vector<uint8_t> dmBuf;
    DWORD winErr = 0;
    HDC hdc = openLabelPrinterJobDC(printerW, safeWmm, safeHmm, requestedDpi, dmBuf, winErr);
    if (!hdc) {
        outError = "تعذر بدء طباعة الملصق المتجهي على (" + target + ") خطأ " + std::to_string(winErr);
        if (!hwWarn.empty()) outError += " — " + hwWarn;
        return false;
    }

    // Physical paper & unprintable hardware offset metrics for guaranteed dead-center placement
    int pageW = GetDeviceCaps(hdc, HORZRES);
    int pageH = GetDeviceCaps(hdc, VERTRES);
    int dpiX = GetDeviceCaps(hdc, LOGPIXELSX);
    int dpiY = GetDeviceCaps(hdc, LOGPIXELSY);
    int physW = GetDeviceCaps(hdc, PHYSICALWIDTH);
    int physH = GetDeviceCaps(hdc, PHYSICALHEIGHT);
    int physOffX = GetDeviceCaps(hdc, PHYSICALOFFSETX);
    int physOffY = GetDeviceCaps(hdc, PHYSICALOFFSETY);
    if (physW <= 0) physW = pageW;
    if (physH <= 0) physH = pageH;

    int targetW = (dpiX > 0) ? static_cast<int>(std::round((safeWmm / 25.4) * dpiX)) : pageW;
    int targetH = (dpiY > 0) ? static_cast<int>(std::round((safeHmm / 25.4) * dpiY)) : pageH;
    if (targetW <= 0) targetW = pageW;
    if (targetH <= 0) targetH = pageH;

    bool allOk = true;

    for (int copy = 0; copy < safeCopies && allOk; ++copy) {
        for (size_t idx = 0; idx < pngPages.size() && allOk; ++idx) {
            const auto& bytes = pngPages[idx];
            if (bytes.empty()) continue;

            HGLOBAL hMem = GlobalAlloc(GMEM_MOVEABLE, bytes.size());
            if (!hMem) {
                outError = "نفاد الذاكرة أثناء تجهيز الملصق";
                allOk = false;
                break;
            }
            void* pMem = GlobalLock(hMem);
            memcpy(pMem, bytes.data(), bytes.size());
            GlobalUnlock(hMem);

            IStream* pStream = nullptr;
            if (FAILED(CreateStreamOnHGlobal(hMem, TRUE, &pStream)) || !pStream) {
                GlobalFree(hMem);
                outError = "فشل إنشاء مجرى صورة الملصق";
                allOk = false;
                break;
            }

            Gdiplus::Bitmap* bmp = Gdiplus::Bitmap::FromStream(pStream);
            if (!bmp || bmp->GetLastStatus() != Gdiplus::Ok) {
                delete bmp;
                pStream->Release();
                outError = "فشل فك تشفير صورة الملصق المتجهي";
                allOk = false;
                break;
            }

            if (StartPage(hdc) <= 0) {
                delete bmp;
                pStream->Release();
                outError = "فشل StartPage لطابعة الملصقات (" + target + ")";
                allOk = false;
                break;
            }

            int imgW = static_cast<int>(bmp->GetWidth());
            int imgH = static_cast<int>(bmp->GetHeight());
            int boxW = std::min(pageW, targetW);
            int boxH = std::min(pageH, targetH);
            // If driver stock matches target label size within ~12%, fill printable area cleanly while keeping aspect ratio
            if (std::abs(pageW - targetW) <= std::max(8, targetW / 8) &&
                std::abs(pageH - targetH) <= std::max(8, targetH / 8)) {
                boxW = pageW;
                boxH = pageH;
            }
            double scale = (imgW > 0 && imgH > 0)
                ? std::min(static_cast<double>(boxW) / imgW, static_cast<double>(boxH) / imgH)
                : 1.0;
            int drawW = std::max(1, static_cast<int>(imgW * scale + 0.5));
            int drawH = std::max(1, static_cast<int>(imgH * scale + 0.5));

            // Strictly dead-center on PHYSICAL label stock, compensating for printer driver hardware margins!
            int destX = (physW - drawW) / 2 - physOffX;
            int destY = (physH - drawH) / 2 - physOffY;
            destX = std::max(0, std::min(destX, std::max(0, pageW - drawW)));
            destY = std::max(0, std::min(destY, std::max(0, pageH - drawH)));

            bool drawn = renderBitmapBandedGdiRect(hdc, bmp, destX, destY, drawW, drawH, true, outError);
            delete bmp;
            pStream->Release();

            if (!drawn || EndPage(hdc) <= 0) {
                if (outError.empty()) outError = "فشل EndPage لطابعة الملصقات (" + target + ")";
                allOk = false;
                break;
            }
        }
    }

    if (allOk) {
        if (EndDoc(hdc) <= 0) {
            outError = "فشل EndDoc في طابور طباعة الملصقات";
            allOk = false;
        }
    } else {
        AbortDoc(hdc);
    }
    DeleteDC(hdc);
    return allOk;
}

} // namespace almizan
