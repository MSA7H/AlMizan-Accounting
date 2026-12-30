#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace almizan {

struct BridgeConfig {
    int port = 9191;
    std::string defaultA4Printer;
    std::string defaultTsplPrinter;
    std::string authToken;
    std::string shopCode = "almizan_shop";
    bool autoOpenApp = true;
};

std::wstring utf8ToWide(const std::string& utf8);
std::string wideToUtf8(const std::wstring& wide);

std::vector<std::string> listWindowsPrinters();
std::string getDefaultWindowsPrinter();
std::string getLocalLanIpUtf8();
std::string getComputerNameUtf8();

BridgeConfig loadBridgeConfig();
bool saveBridgeConfig(const BridgeConfig& cfg);

bool isAutoStartEnabled();
bool setAutoStartEnabled(bool enable);

bool printRawTsplBytes(
    const std::string& printerNameUtf8,
    const std::string& docTitleUtf8,
    const std::vector<uint8_t>& rawBytes,
    std::string& outError
);

bool printA4PngPages(
    const std::string& printerNameUtf8,
    const std::string& docTitleUtf8,
    const std::vector<std::vector<uint8_t>>& pngPages,
    int copies,
    bool monochrome,
    int requestedDpi,
    std::string& outError
);

bool saveArchivedPdf(
    const std::string& docTitleUtf8,
    const std::vector<uint8_t>& pdfBytes,
    std::string& outSavedPathUtf8
);

bool printTestA4Page(
    const std::string& printerNameUtf8,
    const std::string& bridgeUrlUtf8,
    std::string& outError
);

bool resetPrinterQueue(
    const std::string& printerNameUtf8,
    std::string& outMessage
);

bool printVectorLabelPages(
    const std::string& printerNameUtf8,
    const std::string& docTitleUtf8,
    const std::vector<std::vector<uint8_t>>& pngPages,
    int widthMm,
    int heightMm,
    int copies,
    int requestedDpi,
    std::string& outError
);

} // namespace almizan
