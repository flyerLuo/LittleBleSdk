import Foundation

final class FragmentAssembler {
    static let maxMessageSize = 65_536

    private struct Pending {
        let length: Int
        let checksum: UInt32
        let started: UInt64
        var nextIndex = 0
        var bytes = Data()
    }

    private let maxMessageSize: Int
    private var pending: [UInt16: Pending] = [:]

    init(maxMessageSize: Int = FragmentAssembler.maxMessageSize) {
        self.maxMessageSize = maxMessageSize
    }

    func accept(_ fragment: Fragment, now: UInt64 = DispatchTime.now().uptimeNanoseconds) -> Data? {
        pending = pending.filter { now >= $0.value.started && now - $0.value.started <= 10_000_000_000 }
        let id = fragment.transactionId
        if fragment.isStart {
            pending.removeValue(forKey: id)
            guard fragment.fragmentIndex == 0,
                  fragment.totalLength > 0, fragment.totalLength <= maxMessageSize else { return nil }
            if pending.count >= 4, let oldest = pending.min(by: { $0.value.started < $1.value.started }) {
                pending.removeValue(forKey: oldest.key)
            }
            pending[id] = Pending(length: fragment.totalLength, checksum: fragment.checksum, started: now)
        }
        guard var assembly = pending.removeValue(forKey: id),
              fragment.fragmentIndex == assembly.nextIndex,
              fragment.payload.count <= assembly.length - assembly.bytes.count else { return nil }
        assembly.bytes.append(fragment.payload)
        assembly.nextIndex += 1
        if fragment.isEnd {
            guard assembly.bytes.count == assembly.length, crc32(assembly.bytes) == assembly.checksum else { return nil }
            return assembly.bytes
        }
        if assembly.bytes.count < assembly.length {
            pending[id] = assembly
        }
        return nil
    }
}
