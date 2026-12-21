#define _WIN32_WINNT 0x0601
#define WIN32_LEAN_AND_MEAN

#include "win_printer.h"

#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <winspool.h>
#include <objidl.h>
#include <gdiplus.h>
#include <iphlpapi.h>

#include <algorithm>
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

    // Smart auto-selection on first run
    auto printers = listWindowsPrinters();
    if (cfg.defaultA4Printer.empty()) {
        cfg.defaultA4Printer = getDefaultWindowsPrinter();
        if (cfg.defaultA4Printer.empty() && !printers.empty()) {
            cfg.defaultA4Printer = printers.front();
        }
    }
    if (cfg.defaultTsplPrinter.empty()) {
        for (const auto& p : printers) {
            std::string low = p;
            std::transform(low.begin(), low.end(), low.begin(), [](unsigned char c) { return static_cast<char>(tolower(c)); });
            if (low.find("xprinter") != std::string::npos ||
                low.find("tsc") != std::string::npos ||
                low.find("barcode") != std::string::npos ||
                low.find("label") != std::string::npos ||
                low.find("gp-") != std::string::npos ||
                low.find("xp-") != std::string::npos ||
                low.find("rongta") != std::string::npos) {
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

static std::string resolvePrinterName(const std::string& requested) {
    if (!requested.empty()) return requested;
    return getDefaultWindowsPrinter();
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
    std::string target = resolvePrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لم يتم تحديد طابعة باركود ولا توجد طابعة افتراضية في ويندوز";
        return false;
    }

    std::wstring printerW = utf8ToWide(target);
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

static HDC createA4PrinterDC(const std::wstring& printerW, bool monochrome, int requestedDpi, std::vector<uint8_t>& devModeBuf) {
    HANDLE hPrinter = nullptr;
    DEVMODEW* pDevMode = nullptr;
    if (OpenPrinterW(const_cast<LPWSTR>(printerW.c_str()), &hPrinter, nullptr)) {
        LONG dmSize = DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), nullptr, nullptr, 0);
        if (dmSize > 0) {
            devModeBuf.resize(static_cast<size_t>(dmSize));
            pDevMode = reinterpret_cast<DEVMODEW*>(devModeBuf.data());
            if (DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), pDevMode, nullptr, DM_OUT_BUFFER) == IDOK) {
                pDevMode->dmFields |= DM_PAPERSIZE | DM_ORIENTATION | DM_COLOR;
                pDevMode->dmPaperSize = DMPAPER_A4;
                pDevMode->dmOrientation = DMORIENT_PORTRAIT;
                pDevMode->dmColor = monochrome ? DMCOLOR_MONOCHROME : DMCOLOR_COLOR;
                if (requestedDpi >= 150 && requestedDpi <= 1200) {
                    pDevMode->dmFields |= DM_PRINTQUALITY | DM_YRESOLUTION;
                    pDevMode->dmPrintQuality = static_cast<short>(requestedDpi);
                    pDevMode->dmYResolution = static_cast<short>(requestedDpi);
                }
                DocumentPropertiesW(nullptr, hPrinter, const_cast<LPWSTR>(printerW.c_str()), pDevMode, pDevMode, DM_IN_BUFFER | DM_OUT_BUFFER);
            } else {
                pDevMode = nullptr;
            }
        }
        ClosePrinter(hPrinter);
    }
    return CreateDCW(L"WINSPOOL", printerW.c_str(), nullptr, pDevMode);
}

bool printA4PngPages(
    const std::string& printerNameUtf8,
    const std::string& docTitleUtf8,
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
    std::string target = resolvePrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لم يتم تحديد طابعة A4 ولا توجد طابعة افتراضية في ويندوز";
        return false;
    }
    int safeCopies = std::max(1, std::min(copies, 20));
    int safeDpi = std::max(150, std::min(requestedDpi, 1200));
    std::wstring printerW = utf8ToWide(target);
    std::wstring titleW = utf8ToWide(docTitleUtf8.empty() ? "AlMizan A4 Document" : docTitleUtf8);

    std::vector<uint8_t> dmBuf;
    HDC hdc = createA4PrinterDC(printerW, monochrome, safeDpi, dmBuf);
    if (!hdc) {
        outError = "تعذر الاتصال بطابعة A4: " + target + " (رمز الخطأ " + std::to_string(GetLastError()) + ")";
        return false;
    }

    DOCINFOW di{};
    di.cbSize = sizeof(DOCINFOW);
    di.lpszDocName = titleW.c_str();

    if (StartDocW(hdc, &di) <= 0) {
        outError = "فشل StartDocW على طابعة A4 (رمز الخطأ " + std::to_string(GetLastError()) + ")";
        DeleteDC(hdc);
        return false;
    }

    int pageW = GetDeviceCaps(hdc, HORZRES);
    int pageH = GetDeviceCaps(hdc, VERTRES);
    bool allOk = true;

    Gdiplus::ImageAttributes grayAttr;
    if (monochrome) {
        Gdiplus::ColorMatrix grayMatrix = {{
            {0.299f, 0.299f, 0.299f, 0.0f, 0.0f},
            {0.587f, 0.587f, 0.587f, 0.0f, 0.0f},
            {0.114f, 0.114f, 0.114f, 0.0f, 0.0f},
            {0.0f,   0.0f,   0.0f,   1.0f, 0.0f},
            {0.0f,   0.0f,   0.0f,   0.0f, 1.0f}
        }};
        grayAttr.SetColorMatrix(&grayMatrix, Gdiplus::ColorMatrixFlagsDefault, Gdiplus::ColorAdjustTypeBitmap);
    }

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
                delete bmp;
                pStream->Release();
                outError = "فشل StartPage على الطابعة";
                allOk = false;
                break;
            }

            {
                Gdiplus::Graphics graphics(hdc);
                graphics.SetPageUnit(Gdiplus::UnitPixel);
                graphics.SetInterpolationMode(Gdiplus::InterpolationModeHighQualityBicubic);
                graphics.SetSmoothingMode(Gdiplus::SmoothingModeHighQuality);
                graphics.SetPixelOffsetMode(Gdiplus::PixelOffsetModeHighQuality);

                float imgW = static_cast<float>(bmp->GetWidth());
                float imgH = static_cast<float>(bmp->GetHeight());
                float scale = std::min(static_cast<float>(pageW) / imgW, static_cast<float>(pageH) / imgH);
                int drawW = static_cast<int>(imgW * scale);
                int drawH = static_cast<int>(imgH * scale);
                int offsetX = (pageW - drawW) / 2;
                int offsetY = (pageH - drawH) / 2;

                Gdiplus::Rect dstRect(offsetX, offsetY, drawW, drawH);
                if (monochrome) {
                    graphics.DrawImage(bmp, dstRect, 0, 0, static_cast<INT>(bmp->GetWidth()), static_cast<INT>(bmp->GetHeight()), Gdiplus::UnitPixel, &grayAttr);
                } else {
                    graphics.DrawImage(bmp, dstRect);
                }
            }

            EndPage(hdc);
            delete bmp;
            pStream->Release();
        }
    }

    if (allOk) {
        EndDoc(hdc);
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
    std::string target = resolvePrinterName(printerNameUtf8);
    if (target.empty()) {
        outError = "لا توجد طابعة A4 محددة";
        return false;
    }
    std::wstring printerW = utf8ToWide(target);
    std::vector<uint8_t> dmBuf;
    HDC hdc = createA4PrinterDC(printerW, true, 600, dmBuf);
    if (!hdc) {
        outError = "تعذر فتح طابعة A4: " + target;
        return false;
    }

    DOCINFOW di{};
    di.cbSize = sizeof(DOCINFOW);
    di.lpszDocName = L"AlMizan A4 Bridge Test";

    if (StartDocW(hdc, &di) <= 0) {
        outError = "فشل StartDocW لصفحة الاختبار";
        DeleteDC(hdc);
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
        g.DrawString(L"اختبار جسر طباعة نظام الميزان (A4 - Windows 7 32-bit)", -1, &titleFont, titleRect, &rtlFmt, &whiteBrush);

        int boxY = margin + bannerH + static_cast<int>(36 * s);
        g.DrawRectangle(&borderPen, margin, boxY, pageW - margin * 2, static_cast<int>(210 * s));

        std::wstring info =
            L"تمت الطباعة بنجاح عبر جسر ويندوز 7 (32-bit)!\n\n"
            L"الطابعة المختارة: " + printerW + L"\n"
            L"عنوان الشبكة للربط مع تطبيق الأندرويد: " + utf8ToWide(bridgeUrlUtf8) + L"\n"
            L"النظام يدعم طباعة الفواتير والتقارير A4 باللغة العربية وملصقات الباركود TSPL.";

        Gdiplus::RectF bodyRect(static_cast<float>(margin + 20 * s), static_cast<float>(boxY + 24 * s), static_cast<float>(pageW - margin * 2 - 40 * s), static_cast<float>(170 * s));
        g.DrawString(info.c_str(), -1, &bodyFont, bodyRect, &rtlFmt, &darkBrush);

        // Footer
        Gdiplus::RectF footRect(static_cast<float>(margin), static_cast<float>(pageH - margin - 30 * s), static_cast<float>(pageW - margin * 2), static_cast<float>(30 * s));
        g.DrawString(L"Al-Mizan Accounting ERP — Windows 7 32-bit Native Print Bridge", -1, &bodyFont, footRect, nullptr, &darkBrush);
    }

    EndPage(hdc);
    EndDoc(hdc);
    DeleteDC(hdc);
    return true;
}

} // namespace almizan
