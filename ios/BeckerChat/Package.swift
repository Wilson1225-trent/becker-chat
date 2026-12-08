// swift-tools-version: 5.8
import PackageDescription

let package = Package(
    name: "BeckerChat",
    platforms: [
        .iOS(.v16)
    ],
    products: [
        .library(
            name: "BeckerChat",
            targets: ["BeckerChat"]
        )
    ],
    targets: [
        .target(
            name: "BeckerChat",
            path: "."
        )
    ]
)
