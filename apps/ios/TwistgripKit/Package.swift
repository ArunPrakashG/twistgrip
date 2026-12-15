// swift-tools-version: 5.9
// The parts of Twistgrip with no UI: the cluster protocol, the demo bike and ride maths.
// Plain Swift with no UIKit, so `swift test` runs on a Mac without a simulator.
import PackageDescription

let package = Package(
    name: "TwistgripKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "TwistgripProtocol", targets: ["TwistgripProtocol"]),
    ],
    targets: [
        .target(name: "TwistgripProtocol"),
        .testTarget(name: "TwistgripProtocolTests", dependencies: ["TwistgripProtocol"]),
    ]
)
