import Foundation

public enum ReconnectPolicy {
    case `default`
    case disabled
    case custom(baseDelay: TimeInterval, maxDelay: TimeInterval, maxAttempts: Int, jitter: TimeInterval = 0.2)

    func nextDelay(attempt: Int) -> TimeInterval {
        switch self {
        case .disabled:
            return -1
        case .default:
            return backoff(base: 1, limit: 30, jitter: 0.2, attempt: attempt)
        case let .custom(base, limit, attempts, jitter):
            guard attempt < attempts, base.isFinite, limit.isFinite, jitter.isFinite,
                  base > 0, limit >= base, jitter >= 0 else { return -1 }
            return backoff(base: base, limit: limit, jitter: jitter, attempt: attempt)
        }
    }

    private func backoff(base: Double, limit: Double, jitter: Double, attempt: Int) -> Double {
        min(base * pow(2, Double(max(0, attempt))), limit) + (jitter > 0 ? Double.random(in: 0..<jitter) : 0)
    }
}

func sleep(seconds: TimeInterval) async throws {
    let safeSeconds = seconds.isFinite ? min(max(0, seconds), 31_536_000) : 0
    try await Task.sleep(nanoseconds: UInt64(safeSeconds * 1_000_000_000))
}
