#include "bridge_protocol.h"

#include <algorithm>
#include <cctype>
#include <sstream>

namespace almizan {

static const char B64_TABLE[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

std::string base64Encode(const std::vector<uint8_t>& data) {
    std::string out;
    out.reserve(((data.size() + 2) / 3) * 4);
    size_t i = 0;
    while (i < data.size()) {
        uint32_t octetA = i < data.size() ? data[i++] : 0;
        uint32_t octetB = i < data.size() ? data[i++] : 0;
        uint32_t octetC = i < data.size() ? data[i++] : 0;
        uint32_t triple = (octetA << 16) | (octetB << 8) | octetC;
        out.push_back(B64_TABLE[(triple >> 18) & 0x3F]);
        out.push_back(B64_TABLE[(triple >> 12) & 0x3F]);
        out.push_back(B64_TABLE[(triple >> 6) & 0x3F]);
        out.push_back(B64_TABLE[triple & 0x3F]);
    }
    size_t mod = data.size() % 3;
    if (mod == 1) {
        out[out.size() - 1] = '=';
        out[out.size() - 2] = '=';
    } else if (mod == 2) {
        out[out.size() - 1] = '=';
    }
    return out;
}

std::vector<uint8_t> base64Decode(const std::string& input) {
    static int8_t decTable[256];
    static bool initialized = false;
    if (!initialized) {
        for (int i = 0; i < 256; ++i) decTable[i] = -1;
        for (int i = 0; i < 64; ++i) decTable[static_cast<unsigned char>(B64_TABLE[i])] = static_cast<int8_t>(i);
        initialized = true;
    }

    std::vector<uint8_t> out;
    out.reserve((input.size() * 3) / 4);
    uint32_t val = 0;
    int valb = -8;
    for (unsigned char c : input) {
        if (c == '=') break;
        int8_t d = decTable[c];
        if (d == -1) continue; // skip whitespace/newlines
        val = (val << 6) + static_cast<uint32_t>(d);
        valb += 6;
        if (valb >= 0) {
            out.push_back(static_cast<uint8_t>((val >> valb) & 0xFF));
            valb -= 8;
        }
    }
    return out;
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 16);
    for (unsigned char c : s) {
        switch (c) {
            case '\"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    return out;
}

static void skipWhitespace(const std::string& s, size_t& pos) {
    while (pos < s.size() && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\r' || s[pos] == '\n')) {
        ++pos;
    }
}

static bool parseJsonStringAt(const std::string& s, size_t& pos, std::string& out) {
    if (pos >= s.size() || s[pos] != '\"') return false;
    ++pos;
    out.clear();
    while (pos < s.size()) {
        char c = s[pos++];
        if (c == '\"') return true;
        if (c == '\\' && pos < s.size()) {
            char esc = s[pos++];
            switch (esc) {
                case '\"': out.push_back('\"'); break;
                case '\\': out.push_back('\\'); break;
                case '/': out.push_back('/'); break;
                case 'b': out.push_back('\b'); break;
                case 'f': out.push_back('\f'); break;
                case 'n': out.push_back('\n'); break;
                case 'r': out.push_back('\r'); break;
                case 't': out.push_back('\t'); break;
                case 'u': {
                    if (pos + 4 <= s.size()) {
                        unsigned int code = 0;
                        for (int i = 0; i < 4; ++i) {
                            char h = s[pos++];
                            code <<= 4;
                            if (h >= '0' && h <= '9') code |= (h - '0');
                            else if (h >= 'a' && h <= 'f') code |= (h - 'a' + 10);
                            else if (h >= 'A' && h <= 'F') code |= (h - 'A' + 10);
                        }
                        if (code <= 0x7F) {
                            out.push_back(static_cast<char>(code));
                        } else if (code <= 0x7FF) {
                            out.push_back(static_cast<char>(0xC0 | ((code >> 6) & 0x1F)));
                            out.push_back(static_cast<char>(0x80 | (code & 0x3F)));
                        } else {
                            out.push_back(static_cast<char>(0xE0 | ((code >> 12) & 0x0F)));
                            out.push_back(static_cast<char>(0x80 | ((code >> 6) & 0x3F)));
                            out.push_back(static_cast<char>(0x80 | (code & 0x3F)));
                        }
                    }
                    break;
                }
                default: out.push_back(esc); break;
            }
        } else {
            out.push_back(c);
        }
    }
    return false;
}

// Finds value position right after `"key" :` at top-level or nested JSON safely skipping string contents.
static bool findJsonValuePos(const std::string& json, const std::string& key, size_t& valuePos) {
    size_t pos = 0;
    while (pos < json.size()) {
        if (json[pos] == '\"') {
            std::string str;
            if (!parseJsonStringAt(json, pos, str)) return false;
            size_t look = pos;
            skipWhitespace(json, look);
            if (look < json.size() && json[look] == ':') {
                ++look;
                skipWhitespace(json, look);
                if (str == key) {
                    valuePos = look;
                    return true;
                }
                pos = look;
            }
        } else {
            ++pos;
        }
    }
    return false;
}

std::string extractJsonString(const std::string& json, const std::string& key, const std::string& defaultVal) {
    size_t pos = 0;
    if (!findJsonValuePos(json, key, pos)) return defaultVal;
    std::string out;
    if (parseJsonStringAt(json, pos, out)) return out;
    return defaultVal;
}

int extractJsonInt(const std::string& json, const std::string& key, int defaultVal) {
    size_t pos = 0;
    if (!findJsonValuePos(json, key, pos)) return defaultVal;
    if (pos < json.size() && json[pos] == '\"') {
        std::string s;
        if (parseJsonStringAt(json, pos, s)) {
            try { return std::stoi(s); } catch (...) { return defaultVal; }
        }
    }
    size_t start = pos;
    if (pos < json.size() && (json[pos] == '-' || json[pos] == '+')) ++pos;
    while (pos < json.size() && std::isdigit(static_cast<unsigned char>(json[pos]))) ++pos;
    if (pos == start) return defaultVal;
    try {
        return std::stoi(json.substr(start, pos - start));
    } catch (...) {
        return defaultVal;
    }
}

int64_t extractJsonInt64(const std::string& json, const std::string& key, int64_t defaultVal) {
    size_t pos = 0;
    if (!findJsonValuePos(json, key, pos)) return defaultVal;
    if (pos < json.size() && json[pos] == '\"') {
        std::string s;
        if (parseJsonStringAt(json, pos, s)) {
            try { return std::stoll(s); } catch (...) { return defaultVal; }
        }
    }
    size_t start = pos;
    if (pos < json.size() && (json[pos] == '-' || json[pos] == '+')) ++pos;
    while (pos < json.size() && std::isdigit(static_cast<unsigned char>(json[pos]))) ++pos;
    if (pos == start) return defaultVal;
    try {
        return std::stoll(json.substr(start, pos - start));
    } catch (...) {
        return defaultVal;
    }
}

std::vector<std::string> extractJsonStringArray(const std::string& json, const std::string& key) {
    std::vector<std::string> result;
    size_t pos = 0;
    if (!findJsonValuePos(json, key, pos)) return result;
    if (pos >= json.size() || json[pos] != '[') return result;
    ++pos;
    while (pos < json.size()) {
        skipWhitespace(json, pos);
        if (pos >= json.size() || json[pos] == ']') break;
        if (json[pos] == '\"') {
            std::string item;
            if (!parseJsonStringAt(json, pos, item)) break;
            result.push_back(std::move(item));
        } else {
            break;
        }
        skipWhitespace(json, pos);
        if (pos < json.size() && json[pos] == ',') ++pos;
    }
    return result;
}

bool parseHttpRequestHeader(const std::string& headerBlock, HttpRequest& outReq, size_t& outContentLength) {
    outReq = HttpRequest{};
    outContentLength = 0;
    std::istringstream iss(headerBlock);
    std::string requestLine;
    if (!std::getline(iss, requestLine)) return false;
    if (!requestLine.empty() && requestLine.back() == '\r') requestLine.pop_back();

    std::istringstream rl(requestLine);
    std::string version;
    if (!(rl >> outReq.method >> outReq.path >> version)) return false;

    // Strip query string from path if present
    size_t qPos = outReq.path.find('?');
    if (qPos != std::string::npos) {
        outReq.path = outReq.path.substr(0, qPos);
    }

    std::string line;
    while (std::getline(iss, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty()) break;
        size_t colon = line.find(':');
        if (colon == std::string::npos) continue;
        std::string k = line.substr(0, colon);
        std::string v = line.substr(colon + 1);
        std::transform(k.begin(), k.end(), k.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
        size_t first = v.find_first_not_of(" \t");
        if (first != std::string::npos) v = v.substr(first); else v.clear();
        outReq.headers[k] = v;
    }

    auto it = outReq.headers.find("content-length");
    if (it != outReq.headers.end()) {
        try {
            outContentLength = static_cast<size_t>(std::stoull(it->second));
        } catch (...) {
            outContentLength = 0;
        }
    }
    return true;
}

std::string buildHttpResponse(
    int statusCode,
    const std::string& statusText,
    const std::string& contentType,
    const std::string& body
) {
    std::ostringstream oss;
    oss << "HTTP/1.1 " << statusCode << " " << statusText << "\r\n"
        << "Content-Type: " << contentType << "\r\n"
        << "Content-Length: " << body.size() << "\r\n"
        << "Access-Control-Allow-Origin: *\r\n"
        << "Access-Control-Allow-Headers: Content-Type, X-Bridge-Token\r\n"
        << "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
        << "Connection: close\r\n\r\n"
        << body;
    return oss.str();
}

std::vector<uint8_t> buildTestTsplLabel(
    int widthMm,
    int heightMm,
    int gapMm,
    const std::string& title,
    const std::string& sku,
    const std::string& priceText
) {
    int safeW = std::max(20, std::min(widthMm, 110));
    int safeH = std::max(15, std::min(heightMm, 100));
    int safeG = std::max(1, std::min(gapMm, 10));
    int dotsW = safeW * 8;
    int dotsH = safeH * 8;

    // Approximate Code 128B module width (Start + chars + checksum + Stop) and pick crisp narrow bar
    int estModules = static_cast<int>(sku.size() + 3) * 11 + 2;
    int narrow = (estModules * 2 <= static_cast<int>(dotsW * 0.86)) ? 2 : 1;
    int barW = estModules * narrow;
    int barX = std::max(8, (dotsW - barW) / 2);
    int barH = std::max(36, std::min(88, static_cast<int>(dotsH * 0.38)));

    int titleW = static_cast<int>(title.size()) * 16; // TSPL font "3" = 16x24 dots
    int titleX = std::max(8, (dotsW - titleW) / 2);
    int priceW = static_cast<int>(priceText.size()) * 16;
    int priceX = std::max(8, (dotsW - priceW) / 2);

    bool hasPrice = !priceText.empty();
    int totalH = 24 + 8 + barH + 24 + (hasPrice ? (8 + 24) : 0);
    int startY = std::max(6, (dotsH - totalH) / 2);
    int barY = startY + 24 + 8;
    int priceY = barY + barH + 28;

    std::ostringstream cmd;
    cmd << "SIZE " << safeW << " mm," << safeH << " mm\r\n"
        << "GAP " << safeG << " mm,0 mm\r\n"
        << "SHIFT 0\r\n"
        << "OFFSET 0 mm\r\n"
        << "DIRECTION 1,0\r\n"
        << "DENSITY 10\r\n"
        << "REFERENCE 0,0\r\n"
        << "CLS\r\n"
        << "TEXT " << titleX << "," << startY << ",\"3\",0,1,1,\"" << title << "\"\r\n"
        << "BARCODE " << barX << "," << barY << ",\"128\"," << barH << ",2,0," << narrow << "," << narrow << ",\"" << sku << "\"\r\n";
    if (hasPrice) {
        cmd << "TEXT " << priceX << "," << priceY << ",\"3\",0,1,1,\"" << priceText << "\"\r\n";
    }
    cmd << "PRINT 1,1\r\n";
    std::string s = cmd.str();
    return std::vector<uint8_t>(s.begin(), s.end());
}

static std::string toLowerTrimmed(const std::string& s) {
    size_t first = s.find_first_not_of(" \t\r\n");
    if (first == std::string::npos) return "";
    size_t last = s.find_last_not_of(" \t\r\n");
    std::string sub = s.substr(first, last - first + 1);
    std::transform(sub.begin(), sub.end(), sub.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return sub;
}

bool isVirtualA4Sink(const std::string& printerName) {
    std::string low = toLowerTrimmed(printerName);
    if (low.empty()) return false;
    return low == "fax" ||
           low.find("xps document writer") != std::string::npos ||
           low.find("onenote") != std::string::npos ||
           low.find("microsoft shared fax") != std::string::npos;
}

bool isThermalLabelPrinter(const std::string& printerName) {
    std::string low = toLowerTrimmed(printerName);
    if (low.empty()) return false;
    return low.find("xprinter") != std::string::npos ||
           low.find("tsc") != std::string::npos ||
           low.find("barcode") != std::string::npos ||
           low.find("label") != std::string::npos ||
           low.find("gp-") != std::string::npos ||
           low.find("xp-") != std::string::npos ||
           low.find("rongta") != std::string::npos ||
           low.find("zjiang") != std::string::npos ||
           low.find("pos-58") != std::string::npos ||
           low.find("pos-80") != std::string::npos ||
           low.find("pos58") != std::string::npos ||
           low.find("pos80") != std::string::npos;
}

static std::string stripCopySuffix(const std::string& lowName) {
    size_t paren = lowName.rfind('(');
    if (paren != std::string::npos && paren > 2) {
        std::string tail = lowName.substr(paren);
        if (tail.find("copy") != std::string::npos || tail.find("\xd9\x86\xd8\xb3\xd8\xae") != std::string::npos) {
            return toLowerTrimmed(lowName.substr(0, paren));
        }
    }
    return lowName;
}

static std::string matchInstalledPrinter(const std::string& candidate, const std::vector<std::string>& installed) {
    std::string lowCand = toLowerTrimmed(candidate);
    if (lowCand.empty()) return "";

    // 1. Exact string match
    for (const auto& p : installed) {
        if (p == candidate) return p;
    }
    // 2. Case-insensitive trimmed match
    for (const auto& p : installed) {
        if (toLowerTrimmed(p) == lowCand) return p;
    }
    // 3. Base-name match ignoring Windows USB "(Copy 1)" / "(نسخة 1)" suffixes
    std::string baseCand = stripCopySuffix(lowCand);
    for (const auto& p : installed) {
        std::string baseInst = stripCopySuffix(toLowerTrimmed(p));
        if (!baseCand.empty() && baseCand == baseInst) return p;
    }
    // 4. Substring match (e.g. "HP LaserJet P1102" vs "HP LaserJet Professional P1102")
    for (const auto& p : installed) {
        std::string lowInst = toLowerTrimmed(p);
        if (baseCand.size() >= 5 && (lowInst.find(baseCand) != std::string::npos || baseCand.find(lowInst) != std::string::npos)) {
            return p;
        }
    }
    return "";
}

std::string selectBestA4Printer(
    const std::string& requested,
    const std::string& bridgeDefault,
    const std::string& windowsDefault,
    const std::vector<std::string>& installedPrinters
) {
    if (installedPrinters.empty()) {
        if (!requested.empty()) return requested;
        if (!bridgeDefault.empty()) return bridgeDefault;
        return windowsDefault;
    }

    // Find first real physical A4 printer (not Fax/XPS/OneNote and not Thermal Barcode)
    std::string firstPhysicalA4;
    for (const auto& p : installedPrinters) {
        if (!isVirtualA4Sink(p) && !isThermalLabelPrinter(p)) {
            firstPhysicalA4 = p;
            break;
        }
    }

    // 1. Try explicit requested printer from Android if installed (and not accidentally Fax/XPS when a real A4 printer exists)
    std::string matchedReq = matchInstalledPrinter(requested, installedPrinters);
    if (!matchedReq.empty()) {
        if (!firstPhysicalA4.empty() && (isVirtualA4Sink(matchedReq) || isThermalLabelPrinter(matchedReq))) {
            return firstPhysicalA4;
        }
        return matchedReq;
    }

    // 2. Try Bridge saved default A4 printer
    std::string matchedBridge = matchInstalledPrinter(bridgeDefault, installedPrinters);
    if (!matchedBridge.empty()) {
        if (!firstPhysicalA4.empty() && (isVirtualA4Sink(matchedBridge) || isThermalLabelPrinter(matchedBridge))) {
            return firstPhysicalA4;
        }
        return matchedBridge;
    }

    // 3. Try Windows Default Printer
    std::string matchedWin = matchInstalledPrinter(windowsDefault, installedPrinters);
    if (!matchedWin.empty()) {
        if (!firstPhysicalA4.empty() && (isVirtualA4Sink(matchedWin) || isThermalLabelPrinter(matchedWin))) {
            return firstPhysicalA4;
        }
        return matchedWin;
    }

    // 4. First physical A4 printer, or any non-virtual printer, or first installed
    if (!firstPhysicalA4.empty()) return firstPhysicalA4;
    for (const auto& p : installedPrinters) {
        if (!isVirtualA4Sink(p)) return p;
    }
    return installedPrinters.front();
}

bool decodeChunkedHttpBody(const std::string& rawChunked, std::string& outDecoded) {
    outDecoded.clear();
    size_t pos = 0;
    while (pos < rawChunked.size()) {
        size_t lineEnd = rawChunked.find("\r\n", pos);
        if (lineEnd == std::string::npos) return false;
        std::string sizeLine = rawChunked.substr(pos, lineEnd - pos);
        size_t semi = sizeLine.find(';');
        if (semi != std::string::npos) sizeLine = sizeLine.substr(0, semi);
        size_t chunkLen = 0;
        try {
            chunkLen = static_cast<size_t>(std::stoull(sizeLine, nullptr, 16));
        } catch (...) {
            return false;
        }
        pos = lineEnd + 2;
        if (chunkLen == 0) {
            return true;
        }
        if (pos + chunkLen > rawChunked.size()) return false;
        outDecoded.append(rawChunked, pos, chunkLen);
        pos += chunkLen;
        if (pos + 2 <= rawChunked.size() && rawChunked[pos] == '\r' && rawChunked[pos + 1] == '\n') {
            pos += 2;
        }
    }
    return false;
}

} // namespace almizan
