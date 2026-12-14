// swift-tools-version: 6.2
import PackageDescription

let package = Package(
    name: "DeviceBluetoothSDK",
    platforms: [.iOS(.v15)],
    products: [
        .library(name: "DeviceBluetoothSDK", targets: ["DeviceBluetoothSDK"])
    ],
    dependencies: [
        .package(url: "https://github.com/apple/swift-protobuf.git", exact: "1.41.0")
    ],
    targets: [
        .target(
            name: "DeviceBluetoothSDK",
            dependencies: [.product(name: "SwiftProtobuf", package: "swift-protobuf")]
        ),
        .testTarget(name: "DeviceBluetoothSDKTests", dependencies: ["DeviceBluetoothSDK"])
    ],
    swiftLanguageModes: [.v5]
)
