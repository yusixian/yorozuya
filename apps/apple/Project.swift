import ProjectDescription

let project = Project(
    name: "Yorozuya",
    settings: .settings(
        base: [
            "SWIFT_VERSION": "6.0",
            "SWIFT_STRICT_CONCURRENCY": "complete",
            "MARKETING_VERSION": "0.1.0",
            "CURRENT_PROJECT_VERSION": "1",
        ]
    ),
    targets: [
        .target(
            name: "YorozuyaCore",
            destinations: [.iPhone, .iPad, .mac],
            product: .staticFramework,
            bundleId: "dev.yorozuya.core",
            deploymentTargets: .multiplatform(iOS: "18.0", macOS: "15.0"),
            sources: ["Sources/YorozuyaCore/**"],
            resources: ["../../packages/spec/presets/prompts.json"]
        ),
        .target(
            name: "YorozuyaIOS",
            destinations: [.iPhone, .iPad],
            product: .app,
            bundleId: "dev.yorozuya.ios",
            deploymentTargets: .iOS("18.0"),
            infoPlist: .extendingDefault(with: [
                "CFBundleDisplayName": "Yorozuya",
                "NSCameraUsageDescription": "Yorozuya 需要相机权限用于拍摄日文公文、菜单与药袋进行图文解读。",
                "NSMicrophoneUsageDescription": "Yorozuya 需要麦克风权限用于长录音与面对面翻译。",
                "NSFaceIDUsageDescription": "Yorozuya 使用 Face ID 保护你的证件夹与地址夹。",
                "UIBackgroundModes": ["audio"],
                "UILaunchScreen": [:],
            ]),
            sources: ["Sources/YorozuyaIOS/**"],
            dependencies: [
                .target(name: "YorozuyaCore"),
            ]
        ),
        .target(
            name: "YorozuyaMac",
            destinations: .macOS,
            product: .app,
            bundleId: "dev.yorozuya.mac",
            deploymentTargets: .macOS("15.0"),
            infoPlist: .extendingDefault(with: [
                "CFBundleDisplayName": "Yorozuya",
                "CFBundleShortVersionString": "$(MARKETING_VERSION)",
                "CFBundleVersion": "$(CURRENT_PROJECT_VERSION)",
                "SUFeedURL": "https://github.com/yusixian/yorozuya/releases/latest/download/appcast.xml",
                "SUPublicEDKey": "$(SPARKLE_ED_PUBLIC_KEY)",
                "NSMicrophoneUsageDescription": "Yorozuya 需要麦克风权限用于录音整理。",
                "NSScreenCaptureUsageDescription": "Yorozuya 需要屏幕录制权限用于快捷键区域截屏识图翻译。",
            ]),
            sources: ["Sources/YorozuyaMac/**"],
            dependencies: [
                .target(name: "YorozuyaCore"),
                .external(name: "Sparkle"),
            ]
        ),
        .target(
            name: "YorozuyaCoreTests",
            destinations: [.mac],
            product: .unitTests,
            bundleId: "dev.yorozuya.core.tests",
            deploymentTargets: .macOS("15.0"),
            sources: ["Tests/YorozuyaCoreTests/**"],
            dependencies: [
                .target(name: "YorozuyaCore"),
            ]
        ),
    ]
)
