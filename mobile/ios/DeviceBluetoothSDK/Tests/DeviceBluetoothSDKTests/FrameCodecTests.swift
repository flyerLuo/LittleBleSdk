import Foundation
import XCTest
@testable import DeviceBluetoothSDK

final class FrameCodecTests: XCTestCase {
    func testGoldenHelloEnvelopeAtMinimumATTMTU() throws {
        // protocol/test-vectors/hello_envelope.bin
        let message = try GattPayloadCodec.parseHex("08011801200132140a10303132333435363738396162636465661001")
        let firstFrame = try GattPayloadCodec.parseHex("0100010000060000001c9ca5ead8080118012001")
        let codec = FrameCodec()
        let frames = try codec.encode(message: message, maxWriteLength: 20, transactionId: 1)
        XCTAssertEqual(frames.count, 3)
        XCTAssertEqual(frames.first, firstFrame)

        let assembler = FragmentAssembler()
        let results = try frames.map { assembler.accept(try codec.decodeFragment($0)) }
        XCTAssertEqual(results, [nil, nil, message])
    }

    func testRejectsBadChecksumSequenceAndExpiredAssembly() throws {
        let codec = FrameCodec()
        let frames = try codec.encode(message: Data(repeating: 0xFF, count: 30), maxWriteLength: 20, transactionId: 7)
        let fragments = try frames.map(codec.decodeFragment)
        let assembler = FragmentAssembler()

        XCTAssertNil(assembler.accept(fragments[0]))
        XCTAssertNil(assembler.accept(fragments[2]))
        XCTAssertNil(assembler.accept(fragments[1]))

        XCTAssertNil(assembler.accept(fragments[0], now: 0))
        XCTAssertNil(assembler.accept(fragments[1], now: 11_000_000_000))
        XCTAssertNil(assembler.accept(fragments[2], now: 11_000_000_000))

        var corrupt = frames[2]
        corrupt[corrupt.startIndex + 6] ^= 1
        XCTAssertNil(assembler.accept(fragments[0]))
        XCTAssertNil(assembler.accept(fragments[1]))
        XCTAssertNil(assembler.accept(try codec.decodeFragment(corrupt)))
        XCTAssertThrowsError(try codec.decodeFragment(Data(frames[0].dropLast())))
    }

    func testPayloadLengthDoesNotOverflowSingleByte() throws {
        let frames = try FrameCodec().encode(
            message: Data(repeating: 0, count: 520), maxWriteLength: 512, transactionId: UInt16.max
        )
        XCTAssertEqual(frames.map(\.count), [269, 261, 16])
    }

    func testReconnectPolicyBackoff() {
        let policy = ReconnectPolicy.default
        XCTAssertGreaterThanOrEqual(policy.nextDelay(attempt: 0), 1.0)
        XCTAssertLessThanOrEqual(policy.nextDelay(attempt: 10), 30.2)
        let limited = ReconnectPolicy.custom(baseDelay: 1, maxDelay: 3, maxAttempts: 2, jitter: 0)
        XCTAssertEqual(limited.nextDelay(attempt: 0), 1)
        XCTAssertEqual(limited.nextDelay(attempt: 1), 2)
        XCTAssertEqual(limited.nextDelay(attempt: 2), -1)
    }

    @MainActor
    func testUnauthenticatedCommandsAreRestrictedByAllowList() async throws {
        try ProtocolChannel.requireAllowed(.getStatus)
        try ProtocolChannel.requireAllowed(.otaQuery)
        for type: DBSDKMessageType in [.setConfig, .execAction, .otaStart, .otaData, .otaFinish, .UNRECOGNIZED(999)] {
            XCTAssertThrowsError(try ProtocolChannel.requireAllowed(type))
        }
    }
}
