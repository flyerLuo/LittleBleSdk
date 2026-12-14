import Foundation

struct FrameCodec {
    func encode(message: Data, maxWriteLength: Int, transactionId: UInt16) throws -> [Data] {
        guard !message.isEmpty, message.count <= FragmentAssembler.maxMessageSize,
              maxWriteLength >= 20 else {
            throw DeviceSDKError.invalidData("Invalid message size or GATT write limit")
        }

        let checksum = crc32(message)
        var frames: [Data] = []
        var offset = message.startIndex
        while offset < message.endIndex {
            let isStart = frames.isEmpty
            let headerSize = isStart ? 14 : 6
            let length = min(message.endIndex - offset, maxWriteLength - headerSize, 255)
            let end = offset + length
            let flags: UInt8 = (isStart ? 1 : 0) | (end == message.endIndex ? 2 : 0)
            var bytes = Data([flags])
            bytes.appendBigEndian(transactionId)
            bytes.appendBigEndian(UInt16(frames.count))
            bytes.append(UInt8(length))
            if isStart {
                bytes.appendBigEndian(UInt32(message.count))
                bytes.appendBigEndian(checksum)
            }
            bytes.append(contentsOf: message[offset..<end])
            frames.append(bytes)
            offset = end
        }
        return frames
    }

    func decodeFragment(_ data: Data) throws -> Fragment {
        let bytes = [UInt8](data)
        guard bytes.count >= 6, bytes[0] & 0xF0 == 0 else {
            throw DeviceSDKError.invalidData("Invalid fragment header")
        }
        let isStart = bytes[0] & 1 != 0
        let headerSize = isStart ? 14 : 6
        guard bytes[5] > 0, bytes.count == headerSize + Int(bytes[5]) else {
            throw DeviceSDKError.invalidData("Invalid fragment length")
        }
        func read(_ offset: Int, _ length: Int) -> UInt32 {
            bytes[offset..<(offset + length)].reduce(0) { ($0 << 8) | UInt32($1) }
        }
        return Fragment(
            flags: bytes[0], transactionId: UInt16(read(1, 2)), fragmentIndex: Int(read(3, 2)),
            payload: Data(bytes[headerSize...]), totalLength: isStart ? Int(read(6, 4)) : 0,
            checksum: isStart ? read(10, 4) : 0
        )
    }
}

struct Fragment {
    let flags: UInt8
    let transactionId: UInt16
    let fragmentIndex: Int
    let payload: Data
    let totalLength: Int
    let checksum: UInt32

    var isStart: Bool { flags & 1 != 0 }
    var isEnd: Bool { flags & 2 != 0 }
}

func crc32(_ data: Data) -> UInt32 {
    var crc = UInt32.max
    for byte in data {
        crc ^= UInt32(byte)
        for _ in 0..<8 {
            crc = (crc >> 1) ^ (crc & 1 == 1 ? 0xEDB88320 : 0)
        }
    }
    return ~crc
}

private extension Data {
    mutating func appendBigEndian<T: FixedWidthInteger>(_ value: T) {
        var bigEndian = value.bigEndian
        Swift.withUnsafeBytes(of: &bigEndian) { append(contentsOf: $0) }
    }
}
