#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <vector>

namespace almizan {

std::string base64Encode(const std::vector<uint8_t>& data);
std::vector<uint8_t> base64Decode(const std::string& input);

std::string jsonEscape(const std::string& s);
std::string extractJsonString(const std::string& json, const std::string& key, const std::string& defaultVal = "");
int extractJsonInt(const std::string& json, const std::string& key, int defaultVal = 0);
int64_t extractJsonInt64(const std::string& json, const std::string& key, int64_t defaultVal = 0);
std::vector<std::string> extractJsonStringArray(const std::string& json, const std::string& key);

struct HttpRequest {
    std::string method;
    std::string path;
    std::map<std::string, std::string> headers; // lowercased keys
    std::string body;
};

bool parseHttpRequestHeader(const std::string& headerBlock, HttpRequest& outReq, size_t& outContentLength);
std::string buildHttpResponse(
    int statusCode,
    const std::string& statusText,
    const std::string& contentType,
    const std::string& body
);

std::vector<uint8_t> buildTestTsplLabel(
    int widthMm = 50,
    int heightMm = 30,
    int gapMm = 2,
    const std::string& title = "AL-MIZAN ERP",
    const std::string& sku = "ALM-2026-001",
    const std::string& priceText = "15,000 IQD"
);

bool isVirtualA4Sink(const std::string& printerName);
bool isThermalLabelPrinter(const std::string& printerName);
std::string selectBestA4Printer(
    const std::string& requested,
    const std::string& bridgeDefault,
    const std::string& windowsDefault,
    const std::vector<std::string>& installedPrinters
);
bool decodeChunkedHttpBody(const std::string& rawChunked, std::string& outDecoded);

} // namespace almizan
