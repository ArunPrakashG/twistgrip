// swift-tools-version: 5.9
// The parts of Twistgrip with no UI: the cluster protocol, the demo bike, ride maths
// and group rides.
// Plain Swift with no UIKit, so `swift test` runs on a Mac without a simulator.
import PackageDescription

let package = Package(
    name: "TwistgripKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "TwistgripProtocol", targets: ["TwistgripProtocol"]),
        .library(name: "TwistgripRides", targets: ["TwistgripRides"]),
        .library(name: "TwistgripGroups", targets: ["TwistgripGroups"]),
    ],
    targets: [
        .target(name: "TwistgripProtocol"),
        .target(name: "TwistgripRides", dependencies: ["TwistgripProtocol"]),
        .target(name: "TwistgripGroups"),
        .testTarget(name: "TwistgripProtocolTests", dependencies: ["TwistgripProtocol"]),
        .testTarget(name: "TwistgripRidesTests", dependencies: ["TwistgripRides", "TwistgripProtocol", "TwistgripGroups"]),
        .testTarget(name: "TwistgripGroupsTests", dependencies: ["TwistgripGroups"]),
    ]
)
