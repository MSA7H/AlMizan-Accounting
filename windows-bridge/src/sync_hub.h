#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace almizan {

struct SyncHubEvent {
    int64_t seq = 0;
    std::string eventId;
    std::string deviceId;
    std::string actor;
    int64_t timestampMs = 0;
    std::string opType;
    std::string payloadBase64;
};

struct SyncHubSnapshot {
    bool exists = false;
    std::string snapshotId;
    int64_t snapshotSeq = 0;
    std::string actor;
    int64_t timestampMs = 0;
    std::string backupBase64;
};

/**
 * Thread-safe, append-only Multi-Device Sync Hub stored cleanly in sync_data/ beside the Bridge EXE.
 * Guarantees zero lost invoices or stock deductions across 3+ concurrent admin Android devices!
 */
class SyncHub {
public:
    explicit SyncHub(const std::string& baseDirUtf8);
    ~SyncHub();

    static std::string sanitizeShopCode(const std::string& raw);

    bool pushEvent(
        const std::string& shopCode,
        const SyncHubEvent& incoming,
        int64_t& outSeq,
        bool& outDuplicate
    );

    std::vector<SyncHubEvent> pullEvents(
        const std::string& shopCode,
        int64_t sinceSeq,
        size_t maxCount,
        int64_t& outLatestSeq
    );

    bool saveSnapshot(
        const std::string& shopCode,
        const std::string& snapshotId,
        const std::string& actor,
        int64_t timestampMs,
        const std::string& backupBase64,
        int64_t& outSnapshotSeq
    );

    SyncHubSnapshot loadSnapshot(const std::string& shopCode);

    struct SyncShopStats {
        int64_t latestSeq = 0;
        size_t eventCount = 0;
        bool hasSnapshot = false;
        int64_t snapshotSeq = 0;
        std::string lastActor;
        int64_t lastTimestampMs = 0;
    };

    std::vector<std::string> listShopCodes();
    SyncShopStats getShopStats(const std::string& shopCode);
    bool resetShop(const std::string& shopCode);

private:
    std::string baseDir_;
    void* lockImpl_; // CRITICAL_SECTION* on Win32, nullptr on single-thread test host

    void lock();
    void unlock();
    std::string eventsFilePath(const std::string& safeShop) const;
    std::string snapshotFilePath(const std::string& safeShop) const;
    void ensureBaseDir() const;
    std::vector<SyncHubEvent> readAllEventsUnlocked(const std::string& safeShop) const;
};

} // namespace almizan
