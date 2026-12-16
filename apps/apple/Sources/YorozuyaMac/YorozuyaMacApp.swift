import AppKit
import LocalAuthentication
import SwiftUI
import YorozuyaCore

enum MacSidebarSection: String, CaseIterable, Identifiable {
    case records = "记录本"
    case lens = "截屏识图"
    case ask = "万事问"
    case vault = "证件与地址夹"
    case pocket = "离线工具箱"
    case settings = "设置与同步"

    var id: String { rawValue }
    var icon: String {
        switch self {
        case .records: return "book.closed"
        case .lens: return "viewfinder"
        case .ask: return "bubble.left.and.text.bubble.right"
        case .vault: return "person.text.rectangle"
        case .pocket: return "wrench.and.screwdriver"
        case .settings: return "gearshape"
        }
    }
}

@main
struct YorozuyaMacApp: App {
    @State private var store = YorozuyaStore()
    @State private var updater = UpdaterController()

    var body: some Scene {
        WindowGroup("Yorozuya 万事屋") {
            MacMainWorkbenchView(store: store, updater: updater)
                .frame(minWidth: 920, minHeight: 620)
                .tint(YorozuyaPalette.amberAccent)
        }
        .commands {
            CommandGroup(after: .appInfo) {
                Button("检查更新...") {
                    updater.checkForUpdates()
                }
                .disabled(!updater.canCheckForUpdates)
            }
        }

        MenuBarExtra("Yorozuya", systemImage: "character.book.closed.ja") {
            MacMenuBarView(store: store, updater: updater)
        }
        .menuBarExtraStyle(.window)
    }
}

struct MacMenuBarView: View {
    @Bindable var store: YorozuyaStore
    let updater: UpdaterController
    @State private var ocrPreview = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Yorozuya 速查").font(.headline)
                Spacer()
                Button("检查更新") { updater.checkForUpdates() }
                    .font(.caption)
                    .disabled(!updater.canCheckForUpdates)
            }

            Button {
                Task {
                    ocrPreview = (try? await MacScreenCaptureOcr.captureInteractiveRegionText()) ?? ""
                }
            } label: {
                Label("区域截屏识图（Vision OCR）", systemImage: "viewfinder")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)

            if !ocrPreview.isEmpty {
                Text(ocrPreview)
                    .font(.caption)
                    .lineLimit(6)
                    .textSelection(.enabled)
                    .padding(8)
                    .background(.quaternary, in: RoundedRectangle(cornerRadius: 8))
            }

            Divider()
            if let addr = store.activeVaultItems.first(where: { $0.kind == "address_card" }) {
                Text("快捷地址复制：\(addr.title)").font(.caption).foregroundStyle(.secondary)
                ForEach(addr.fields.prefix(3)) { field in
                    Button {
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString(field.value, forType: .string)
                    } label: {
                        HStack {
                            Text(field.label).font(.caption).foregroundStyle(.secondary)
                            Spacer()
                            Text(field.value).font(.caption.monospaced()).lineLimit(1)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }

            Divider()
            HStack {
                if let era = PocketCalculators.gregorianToEra(Calendar.current.component(.year, from: Date())) {
                    Text("今年：\(era.displayJa)").font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Button("立即同步") { Task { await store.runE2eeSync() } }
                    .font(.caption)
            }
        }
        .padding(14)
        .frame(width: 320)
    }
}

struct MacMainWorkbenchView: View {
    @Bindable var store: YorozuyaStore
    let updater: UpdaterController
    @State private var selection: MacSidebarSection? = .records
    @State private var selectedRecordId: String?

    var body: some View {
        NavigationSplitView {
            List(MacSidebarSection.allCases, selection: $selection) { sec in
                Label(sec.rawValue, systemImage: sec.icon).tag(sec)
            }
            .navigationSplitViewColumnWidth(min: 170, ideal: 200)
        } detail: {
            switch selection ?? .records {
            case .records:
                HSplitView {
                    List(store.activeRecords, selection: $selectedRecordId) { rec in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(rec.title).font(.headline).lineLimit(1)
                            Text(rec.summary.isEmpty ? rec.markdownResult : rec.summary)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(2)
                        }
                        .tag(rec.id)
                    }
                    .frame(minWidth: 260, idealWidth: 300)

                    if let rec = store.activeRecords.first(where: { $0.id == selectedRecordId }) ?? store.activeRecords.first {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 12) {
                                Text(rec.title).font(.title2.bold())
                                Text(rec.markdownResult).textSelection(.enabled)
                            }
                            .padding(24)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    } else {
                        ContentUnavailableView("暂无记录", systemImage: "doc.text")
                    }
                }
            case .lens:
                MacLensView(store: store)
            case .ask:
                MacAskView(store: store)
            case .vault:
                MacVaultView(store: store)
            case .pocket:
                MacPocketView()
            case .settings:
                MacSettingsView(store: store, updater: updater)
            }
        }
    }
}

struct MacLensView: View {
    @Bindable var store: YorozuyaStore
    @State private var ocrText = ""
    @State private var translation = ""
    @State private var busy = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("桌面区域截屏识图（Apple Vision OCR + AI 精校）").font(.title3.bold())
                Spacer()
                Button {
                    Task {
                        ocrText = (try? await MacScreenCaptureOcr.captureInteractiveRegionText()) ?? ""
                    }
                } label: {
                    Label("框选截屏识图", systemImage: "viewfinder")
                }
                .buttonStyle(.borderedProminent)
            }

            HSplitView {
                VStack(alignment: .leading) {
                    Text("识别到的日文/原文").font(.caption).foregroundStyle(.secondary)
                    TextEditor(text: $ocrText)
                        .font(.body)
                        .border(Color.secondary.opacity(0.2))
                    Button(busy ? "正在翻译精校..." : "AI 翻译与解读") {
                        Task { await translateOcr() }
                    }
                    .disabled(ocrText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || busy)
                }
                .padding(.trailing, 8)

                ScrollView {
                    Text(translation.isEmpty ? "翻译与要点解读将显示在这里" : translation)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .textSelection(.enabled)
                        .padding()
                }
                .background(.quaternary.opacity(0.3), in: RoundedRectangle(cornerRadius: 12))
            }
        }
        .padding(24)
    }

    private func translateOcr() async {
        guard let provider = store.defaultProvider else {
            translation = "请先在「设置与同步」中添加 AI 供应商。"
            return
        }
        busy = true
        translation = ""
        defer { busy = false }
        let client = YorozuyaAiClient()
        do {
            for try await delta in client.streamCompletion(
                provider: provider,
                apiKey: store.apiKey(for: provider),
                systemPrompt: "你是 Yorozuya 万事屋翻译助手。先给出自然准确的简体中文译文，再解释关键日语表达。",
                messages: [AiChatMessage(role: "user", text: ocrText)]
            ) {
                translation += delta
            }
            store.addRecord(
                RecordItem(
                    toolType: "lens",
                    title: "桌面识图 · \(ocrText.prefix(24))",
                    summary: String(translation.prefix(120)),
                    markdownResult: translation,
                    tags: ["lens", "macos"]
                )
            )
        } catch {
            translation = "翻译失败：\(error.localizedDescription)"
        }
    }
}

struct MacAskView: View {
    @Bindable var store: YorozuyaStore
    @State private var input = ""
    @State private var output = ""
    @State private var sending = false

    var body: some View {
        VStack(spacing: 12) {
            ScrollView {
                Text(output.isEmpty ? "在下方输入任何在日生活问题，回复将自动保存并 E2EE 同步。" : output)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .textSelection(.enabled)
                    .padding(24)
            }
            HStack {
                TextField("问万事屋...", text: $input)
                    .textFieldStyle(.roundedBorder)
                    .onSubmit { Task { await send() } }
                Button("发送") { Task { await send() } }
                    .buttonStyle(.borderedProminent)
                    .disabled(input.trimmingCharacters(in: .whitespaces).isEmpty || sending)
            }
            .padding()
        }
    }

    private func send() async {
        let q = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, let provider = store.defaultProvider else {
            output = "请先在「设置与同步」添加 AI 供应商。"
            return
        }
        sending = true
        input = ""
        output = ""
        defer { sending = false }
        let client = YorozuyaAiClient()
        do {
            for try await delta in client.streamCompletion(
                provider: provider,
                apiKey: store.apiKey(for: provider),
                systemPrompt: "你是 Yorozuya 万事屋的在日生活助手，请用简洁清晰的简体中文回答。",
                messages: [AiChatMessage(role: "user", text: q)]
            ) {
                output += delta
            }
            store.addRecord(
                RecordItem(
                    toolType: "ask",
                    title: String(q.prefix(40)),
                    summary: String(output.prefix(120)),
                    markdownResult: output,
                    tags: ["ask"]
                )
            )
        } catch {
            output = "请求失败：\(error.localizedDescription)"
        }
    }
}

struct MacVaultView: View {
    @Bindable var store: YorozuyaStore
    @State private var unlocked = false

    var body: some View {
        Group {
            if !unlocked {
                VStack(spacing: 14) {
                    Image(systemName: "touchid").font(.system(size: 44)).foregroundStyle(YorozuyaPalette.amberAccent)
                    Text("证件夹与地址夹已受 Touch ID / 系统密码保护").font(.headline)
                    Button("解锁查看") { unlock() }.buttonStyle(.borderedProminent)
                }
            } else {
                List {
                    ForEach(store.activeVaultItems) { item in
                        Section(item.title) {
                            ForEach(item.fields) { field in
                                HStack {
                                    Text(field.label).foregroundStyle(.secondary).frame(width: 120, alignment: .leading)
                                    Text(field.value).font(.body.monospaced()).textSelection(.enabled)
                                    Spacer()
                                    Button("复制") {
                                        NSPasteboard.general.clearContents()
                                        NSPasteboard.general.setString(field.value, forType: .string)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .padding()
    }

    private func unlock() {
        let ctx = LAContext()
        var err: NSError?
        if ctx.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) {
            ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "解锁 Yorozuya 证件夹") { ok, _ in
                Task { @MainActor in unlocked = ok }
            }
        } else {
            unlocked = true
        }
    }
}

struct MacPocketView: View {
    @State private var amount = "5500"
    @State private var year = "2026"
    @State private var sqm = "25"

    var body: some View {
        Form {
            Section("日本消费税速算（10%）") {
                TextField("日元金额", text: $amount)
                let tax = PocketCalculators.calculateJapanTax(amount: Double(amount) ?? 0)
                Text("含税：¥\(tax.totalWithTax)（税额 ¥\(tax.taxAmount)）· \(tax.taxFreeEligible ? "已达免税门槛" : "未满 ¥5,000")")
            }
            Section("和历换算") {
                TextField("西历年份", text: $year)
                if let era = PocketCalculators.gregorianToEra(Int(year) ?? 2026) {
                    Text("\(era.gregorianYear)年 = \(era.displayJa)（\(era.eraCode)\(era.eraYear)）")
                }
            }
            Section("面积换算") {
                TextField("平方米 (㎡)", text: $sqm)
                let area = PocketCalculators.convertArea(sqm: Double(sqm) ?? 0)
                Text("\(area.sqm) ㎡ = \(area.tsubo) 坪 = \(area.tatamiEdo) 畳")
            }
        }
        .formStyle(.grouped)
    }
}

struct MacSettingsView: View {
    @Bindable var store: YorozuyaStore
    let updater: UpdaterController
    @State private var name = "OpenAI"
    @State private var baseUrl = "https://api.openai.com/v1"
    @State private var model = "gpt-4o-mini"
    @State private var apiKey = ""
    @State private var recoveryInput = ""

    var body: some View {
        Form {
            Section("应用更新（Sparkle 2）") {
                Button("检查新版本...") { updater.checkForUpdates() }
                    .disabled(!updater.canCheckForUpdates)
            }
            Section("BYOK 供应商") {
                TextField("名称", text: $name)
                TextField("Base URL", text: $baseUrl)
                TextField("模型", text: $model)
                SecureField("API Key（存入 Keychain）", text: $apiKey)
                Button("添加供应商") {
                    store.addProvider(
                        ProviderProfile(name: name, protocol: .openaiCompatible, baseUrl: baseUrl, defaultModel: model),
                        apiKey: apiKey
                    )
                    apiKey = ""
                }
            }
            Section("E2EE 端到端加密同步") {
                Toggle("通过 iCloud Keychain 与 iPhone 共享主密钥", isOn: $store.iCloudKeychainEnabled)
                if let key = store.currentRecoveryKey() {
                    Text(key).font(.caption.monospaced()).textSelection(.enabled)
                }
                Button("生成新的 E2EE 主密钥") { _ = try? store.generateNewSyncKey() }
                TextField("导入 Recovery Key", text: $recoveryInput)
                Button("导入密钥") {
                    try? store.importRecoveryKey(recoveryInput)
                    recoveryInput = ""
                }
                Button(store.isSyncing ? "正在同步..." : "立即同步") {
                    Task { await store.runE2eeSync() }
                }
                if !store.syncStatusMessage.isEmpty {
                    Text(store.syncStatusMessage).font(.caption).foregroundStyle(.secondary)
                }
            }
        }
        .formStyle(.grouped)
    }
}
