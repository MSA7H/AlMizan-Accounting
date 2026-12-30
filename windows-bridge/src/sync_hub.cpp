#include "sync_hub.h"
#include "bridge_protocol.h"

#ifdef _WIN32
#define _WIN32_WINNT 0x0601
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include "win_printer.h"
#else
#include <sys/stat.h>
#endif

#include <algorithm>
#include <cstdio>
#include <fstream>
#include <set>
#include <sstream>
#ifndef _WIN32
#include <dirent.h>
#endif

namespace almizan {

SyncHub::SyncHub(const std::string& baseDirUtf8) : baseDir_(baseDirUtf8), lockImpl_(nullptr) {
#ifdef _WIN32
    auto* cs = new CRITICAL_SECTION();
    InitializeCriticalSection(cs);
    lockImpl_ = cs;
#endif
    ensureBaseDir();
}

SyncHub::~SyncHub() {
#ifdef _WIN32
    if (lockImpl_) {
        auto* cs = reinterpret_cast<CRITICAL_SECTION*>(lockImpl_);
        DeleteCriticalSection(cs);
        delete cs;
        lockImpl_ = nullptr;
    }
#endif
}

void SyncHub::lock() {
#ifdef _WIN32
    if (lockImpl_) EnterCriticalSection(reinterpret_cast<CRITICAL_SECTION*>(lockImpl_));
#endif
}

void SyncHub::unlock() {
#ifdef _WIN32
    if (lockImpl_) LeaveCriticalSection(reinterpret_cast<CRITICAL_SECTION*>(lockImpl_));
#endif
}

std::string SyncHub::sanitizeShopCode(const std::string& raw) {
    std::string out;
    for (unsigned char c : raw) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
            out.push_back(static_cast<char>(c));
        }
    }
    if (out.empty()) return "default_shop";
    if (out.size() > 40) out.resize(40);
    return out;
}

void SyncHub::ensureBaseDir() const {
#ifdef _WIN32
    std::wstring w = utf8ToWide(baseDir_);
    CreateDirectoryW(w.c_str(), nullptr);
#else
    mkdir(baseDir_.c_str(), 0755);
#endif
}

std::string SyncHub::eventsFilePath(const std::string& safeShop) const {
#ifdef _WIN32
    return baseDir_ + "\\" + safeShop + "_events.tsv";
#else
    return baseDir_ + "/" + safeShop + "_events.tsv";
#endif
}

std::string SyncHub::snapshotFilePath(const std::string& safeShop) const {
#ifdef _WIN32
    return baseDir_ + "\\" + safeShop + "_snapshot.json";
#else
    return baseDir_ + "/" + safeShop + "_snapshot.json";
#endif
}

static std::string sanitizeTabField(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    for (char c : s) {
        if (c == '\t' || c == '\r' || c == '\n') out.push_back(' ');
        else out.push_back(c);
    }
    return out;
}

static bool writeStringToFile(const std::string& pathUtf8, const std::string& data, bool append) {
#ifdef _WIN32
    std::wstring w = utf8ToWide(pathUtf8);
    DWORD disp = append ? OPEN_ALWAYS : CREATE_ALWAYS;
    HANDLE hf = CreateFileW(w.c_str(), GENERIC_WRITE, FILE_SHARE_READ, nullptr, disp, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (hf == INVALID_HANDLE_VALUE) return false;
    if (append) {
        SetFilePointer(hf, 0, nullptr, FILE_END);
    }
    DWORD written = 0;
    BOOL ok = WriteFile(hf, data.data(), static_cast<DWORD>(data.size()), &written, nullptr);
    CloseHandle(hf);
    return ok != 0 && written == data.size();
#else
    std::ofstream ofs(pathUtf8, append ? (std::ios::binary | std::ios::app) : (std::ios::binary | std::ios::trunc));
    if (!ofs.is_open()) return false;
    ofs.write(data.data(), static_cast<std::streamsize>(data.size()));
    return ofs.good();
#endif
}

static bool readFileToString(const std::string& pathUtf8, std::string& out) {
#ifdef _WIN32
    std::wstring w = utf8ToWide(pathUtf8);
    HANDLE hf = CreateFileW(w.c_str(), GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (hf == INVALID_HANDLE_VALUE) return false;
    LARGE_INTEGER sz{};
    if (!GetFileSizeEx(hf, &sz) || sz.QuadPart <= 0) {
        CloseHandle(hf);
        out.clear();
        return true;
    }
    out.resize(static_cast<size_t>(sz.QuadPart));
    DWORD readBytes = 0;
    BOOL ok = ReadFile(hf, &out[0], static_cast<DWORD>(out.size()), &readBytes, nullptr);
    CloseHandle(hf);
    if (!ok) {
        out.clear();
        return false;
    }
    out.resize(readBytes);
    return true;
#else
    std::ifstream ifs(pathUtf8, std::ios::binary);
    if (!ifs.is_open()) return false;
    std::ostringstream ss;
    ss << ifs.rdbuf();
    out = ss.str();
    return true;
#endif
}

std::vector<SyncHubEvent> SyncHub::readAllEventsUnlocked(const std::string& safeShop) const {
    std::vector<SyncHubEvent> list;
    std::string content;
    if (!readFileToString(eventsFilePath(safeShop), content) || content.empty()) return list;

    std::istringstream iss(content);
    std::string line;
    while (std::getline(iss, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty()) continue;

        std::vector<std::string> cols;
        size_t start = 0;
        while (cols.size() < 6) {
            size_t tab = line.find('\t', start);
            if (tab == std::string::npos) break;
            cols.push_back(line.substr(start, tab - start));
            start = tab + 1;
        }
        cols.push_back(line.substr(start));
        if (cols.size() < 7) continue;

        SyncHubEvent ev;
        try {
            ev.seq = std::stoll(cols[0]);
            ev.eventId = cols[1];
            ev.deviceId = cols[2];
            ev.actor = cols[3];
            ev.timestampMs = std::stoll(cols[4]);
            ev.opType = cols[5];
            ev.payloadBase64 = cols[6];
            list.push_back(std::move(ev));
        } catch (...) {
            // Skip malformed line safely
        }
    }
    return list;
}

bool SyncHub::pushEvent(
    const std::string& shopCode,
    const SyncHubEvent& incoming,
    int64_t& outSeq,
    bool& outDuplicate
) {
    if (incoming.eventId.empty() || incoming.opType.empty()) return false;
    std::string safeShop = sanitizeShopCode(shopCode);
    lock();
    ensureBaseDir();
    auto existing = readAllEventsUnlocked(safeShop);
    int64_t maxSeq = 0;
    for (const auto& ev : existing) {
        if (ev.seq > maxSeq) maxSeq = ev.seq;
        if (ev.eventId == incoming.eventId) {
            outSeq = ev.seq;
            outDuplicate = true;
            unlock();
            return true;
        }
    }

    int64_t nextSeq = maxSeq + 1;
    std::ostringstream row;
    row << nextSeq << '\t'
        << sanitizeTabField(incoming.eventId) << '\t'
        << sanitizeTabField(incoming.deviceId) << '\t'
        << sanitizeTabField(incoming.actor) << '\t'
        << incoming.timestampMs << '\t'
        << sanitizeTabField(incoming.opType) << '\t'
        << sanitizeTabField(incoming.payloadBase64) << '\n';

    bool ok = writeStringToFile(eventsFilePath(safeShop), row.str(), true);
    outSeq = nextSeq;
    outDuplicate = false;
    unlock();
    return ok;
}

std::vector<SyncHubEvent> SyncHub::pullEvents(
    const std::string& shopCode,
    int64_t sinceSeq,
    size_t maxCount,
    int64_t& outLatestSeq
) {
    std::string safeShop = sanitizeShopCode(shopCode);
    lock();
    auto all = readAllEventsUnlocked(safeShop);
    unlock();

    outLatestSeq = 0;
    std::vector<SyncHubEvent> result;
    for (const auto& ev : all) {
        if (ev.seq > outLatestSeq) outLatestSeq = ev.seq;
        if (ev.seq > sinceSeq && result.size() < maxCount) {
            result.push_back(ev);
        }
    }
    return result;
}

bool SyncHub::saveSnapshot(
    const std::string& shopCode,
    const std::string& snapshotId,
    const std::string& actor,
    int64_t timestampMs,
    const std::string& backupBase64,
    int64_t& outSnapshotSeq
) {
    if (snapshotId.empty() || backupBase64.empty()) return false;
    std::string safeShop = sanitizeShopCode(shopCode);
    lock();
    ensureBaseDir();
    auto all = readAllEventsUnlocked(safeShop);
    int64_t latestSeq = 0;
    for (const auto& ev : all) {
        if (ev.seq > latestSeq) latestSeq = ev.seq;
    }

    std::ostringstream oss;
    oss << "{\"snapshotId\":\"" << jsonEscape(snapshotId) << "\","
        << "\"snapshotSeq\":" << latestSeq << ","
        << "\"actor\":\"" << jsonEscape(actor) << "\","
        << "\"ts\":" << timestampMs << ","
        << "\"backupBase64\":\"" << jsonEscape(backupBase64) << "\"}";

    bool ok = writeStringToFile(snapshotFilePath(safeShop), oss.str(), false);
    outSnapshotSeq = latestSeq;
    unlock();
    return ok;
}

SyncHubSnapshot SyncHub::loadSnapshot(const std::string& shopCode) {
    std::string safeShop = sanitizeShopCode(shopCode);
    std::string raw;
    lock();
    bool found = readFileToString(snapshotFilePath(safeShop), raw);
    unlock();

    SyncHubSnapshot snap;
    if (!found || raw.empty()) return snap;
    snap.snapshotId = extractJsonString(raw, "snapshotId", "");
    snap.snapshotSeq = extractJsonInt64(raw, "snapshotSeq", 0);
    snap.actor = extractJsonString(raw, "actor", "");
    snap.timestampMs = extractJsonInt64(raw, "ts", 0);
    snap.backupBase64 = extractJsonString(raw, "backupBase64", "");
    snap.exists = !snap.snapshotId.empty() && !snap.backupBase64.empty();
    return snap;
}

std::vector<std::string> SyncHub::listShopCodes() {
    std::set<std::string> shops;
    auto inspectName = [&](const std::string& fname) {
        const std::string evSuffix = "_events.tsv";
        const std::string snapSuffix = "_snapshot.json";
        if (fname.size() > evSuffix.size() &&
            fname.compare(fname.size() - evSuffix.size(), evSuffix.size(), evSuffix) == 0) {
            shops.insert(fname.substr(0, fname.size() - evSuffix.size()));
        } else if (fname.size() > snapSuffix.size() &&
            fname.compare(fname.size() - snapSuffix.size(), snapSuffix.size(), snapSuffix) == 0) {
            shops.insert(fname.substr(0, fname.size() - snapSuffix.size()));
        }
    };

    lock();
    ensureBaseDir();
#ifdef _WIN32
    std::wstring pattern = utf8ToWide(baseDir_ + "\\*");
    WIN32_FIND_DATAW fd{};
    HANDLE hf = FindFirstFileW(pattern.c_str(), &fd);
    if (hf != INVALID_HANDLE_VALUE) {
        do {
            if ((fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) == 0) {
                inspectName(wideToUtf8(fd.cFileName));
            }
        } while (FindNextFileW(hf, &fd));
        FindClose(hf);
    }
#else
    DIR* dir = opendir(baseDir_.c_str());
    if (dir) {
        struct dirent* ent = nullptr;
        while ((ent = readdir(dir)) != nullptr) {
            inspectName(ent->d_name);
        }
        closedir(dir);
    }
#endif
    unlock();

    return std::vector<std::string>(shops.begin(), shops.end());
}

SyncHub::SyncShopStats SyncHub::getShopStats(const std::string& shopCode) {
    std::string safeShop = sanitizeShopCode(shopCode);
    SyncShopStats st;
    lock();
    auto all = readAllEventsUnlocked(safeShop);
    std::string rawSnap;
    bool snapFound = readFileToString(snapshotFilePath(safeShop), rawSnap);
    unlock();

    st.eventCount = all.size();
    for (const auto& ev : all) {
        if (ev.seq >= st.latestSeq) {
            st.latestSeq = ev.seq;
            st.lastActor = ev.actor;
            st.lastTimestampMs = ev.timestampMs;
        }
    }
    if (snapFound && !rawSnap.empty()) {
        std::string sid = extractJsonString(rawSnap, "snapshotId", "");
        if (!sid.empty()) {
            st.hasSnapshot = true;
            st.snapshotSeq = extractJsonInt64(rawSnap, "snapshotSeq", 0);
            if (st.lastActor.empty()) {
                st.lastActor = extractJsonString(rawSnap, "actor", "");
                st.lastTimestampMs = extractJsonInt64(rawSnap, "ts", 0);
            }
        }
    }
    return st;
}

bool SyncHub::resetShop(const std::string& shopCode) {
    std::string safeShop = sanitizeShopCode(shopCode);
    lock();
    std::string evPath = eventsFilePath(safeShop);
    std::string snapPath = snapshotFilePath(safeShop);
#ifdef _WIN32
    DeleteFileW(utf8ToWide(evPath).c_str());
    DeleteFileW(utf8ToWide(snapPath).c_str());
#else
    std::remove(evPath.c_str());
    std::remove(snapPath.c_str());
#endif
    unlock();
    return true;
}

} // namespace almizan
