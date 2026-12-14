import Foundation

/// Serializes complete commands and raw operations on a session.
@MainActor
final class GattOperationQueue {
    private struct Job {
        let id: UUID
        let run: @MainActor () async -> Void
        let reject: (Error) -> Void
    }

    private var pending: [Job] = []
    private var active: (id: UUID, task: Task<Void, Never>)?
    private var closed = false

    func run<Value>(_ operation: @escaping @MainActor () async throws -> Value) async throws -> Value {
        let id = UUID()
        return try await withTaskCancellationHandler {
            try Task.checkCancellation()
            guard !closed else { throw DeviceSDKError.connectionLost }
            return try await withCheckedThrowingContinuation { continuation in
                pending.append(Job(id: id, run: {
                    do {
                        try Task.checkCancellation()
                        let value = try await operation()
                        try Task.checkCancellation()
                        continuation.resume(returning: value)
                    } catch {
                        continuation.resume(throwing: error)
                    }
                }, reject: { continuation.resume(throwing: $0) }))
                startNext()
            }
        } onCancel: {
            Task { @MainActor in self.cancel(id) }
        }
    }

    func close(error: Error) {
        closed = true
        let jobs = pending
        pending.removeAll()
        for job in jobs { job.reject(error) }
        // The active job's transport completion is driven by link teardown.
    }

    private func cancel(_ id: UUID) {
        if let index = pending.firstIndex(where: { $0.id == id }) {
            pending.remove(at: index).reject(CancellationError())
        } else if let active, active.id == id {
            active.task.cancel()
        }
    }

    private func startNext() {
        guard !closed, active == nil, !pending.isEmpty else { return }
        let job = pending.removeFirst()
        active = (job.id, Task {
            await job.run()
            active = nil
            startNext()
        })
    }
}
