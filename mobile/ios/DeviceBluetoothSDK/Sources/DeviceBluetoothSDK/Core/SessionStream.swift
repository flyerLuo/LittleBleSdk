import Foundation

@MainActor
final class SessionStream<Value> {
    private let policy: AsyncStream<Value>.Continuation.BufferingPolicy
    private var latest: Value?
    private var continuations: [UUID: AsyncStream<Value>.Continuation] = [:]
    private var finished = false

    init(policy: AsyncStream<Value>.Continuation.BufferingPolicy, initial: Value? = nil) {
        self.policy = policy
        latest = initial
    }

    func stream() -> AsyncStream<Value> {
        AsyncStream(bufferingPolicy: policy) { continuation in
            if let latest { continuation.yield(latest) }
            guard !finished else {
                continuation.finish()
                return
            }
            let token = UUID()
            continuations[token] = continuation
            continuation.onTermination = { [weak self] _ in
                Task { @MainActor in self?.continuations.removeValue(forKey: token) }
            }
        }
    }

    @discardableResult
    func emit(_ value: Value, retain: Bool = false) -> Bool {
        if retain { latest = value }
        var delivered = true
        for continuation in continuations.values {
            if case .dropped = continuation.yield(value) { delivered = false }
        }
        return delivered
    }

    func finish() {
        finished = true
        for continuation in continuations.values { continuation.finish() }
        continuations.removeAll()
    }
}
