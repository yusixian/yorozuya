import AppIntents
import LocalAuthentication
import PhotosUI
import SwiftUI
import UIKit
import YorozuyaCore

@main
struct YorozuyaIOSApp: App {
    @State private var store = YorozuyaStore()

    var body: some Scene {
        WindowGroup {
            IOSRootTabView(store: store)
                .tint(YorozuyaPalette.amberAccent)
        }
    }
}

/// iOS 快捷指令（Shortcuts / Action Button）替代无障碍浮镜译：
/// 截屏后一键调用 Apple Vision 端侧零体积 OCR 提取日文文本。
struct RecognizeScreenshotTextIntent: AppIntent {
    static let title: LocalizedStringResource = "识图提取日文文字（Yorozuya）"
    static let description = IntentDescription("使用 Apple Vision 端侧 OCR 提取截屏或照片中的日文与中文文字，无需无障碍权限。")

    @Parameter(title: "截图或照片")
    var image: IntentFile

    func perform() async throws -> some IntentResult & ReturnsValue<String> {
        guard let uiImage = UIImage(data: image.data), let cg = uiImage.cgImage else {
            return .result(value: "无法解析图片内容")
        }
        let text = try await VisionOcrEngine.recognizeText(from: cg)
        return .result(value: text.isEmpty ? "未识别到文字" : text)
    }
}

struct IOSRootTabView: View {
    @Bindable var store: YorozuyaStore

    var body: some View {
        TabView {
            IOSRecordsView(store: store)
                .tabItem { Label("记录", systemImage: "book.closed") }

            IOSVisionView(store: store)
                .tabItem { Label("识图", systemImage: "viewfinder") }

            IOSAskView(store: store)
                .tabItem { Label("万事问", systemImage: "bubble.left.and.text.bubble.right") }

            IOSVaultView(store: store)
                .tabItem { Label("证件夹", systemImage: "person.text.rectangle") }

            IOSPocketView()
                .tabItem { Label("工具箱", systemImage: "wrench.and.screwdriver") }

            IOSSettingsView(store: store)
                .tabItem { Label("设置", systemImage: "gearshape") }
        }
    }
}

struct IOSRecordsView: View {
    @Bindable var store: YorozuyaStore
    @State private var searchText = ""

    private var filtered: [RecordItem] {
        guard !searchText.isEmpty else { return store.activeRecords }
        let q = searchText.lowercased()
        return store.activeRecords.filter {
            $0.title.lowercased().contains(q) || $0.markdownResult.lowercased().contains(q)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                if filtered.isEmpty {
                    ContentUnavailableView(
                        "暂无记录",
                        systemImage: "doc.text.magnifyingglass",
                        description: Text("使用「识图」或「万事问」创建记录，或在设置中开启 E2EE 同步。")
                    )
                } else {
                    ForEach(filtered) { rec in
                        NavigationLink {
                            ScrollView {
                                VStack(alignment: .leading, spacing: 12) {
                                    Text(rec.title).font(.title3.bold())
                                    Text(rec.markdownResult)
                                        .textSelection(.enabled)
                                }
                                .padding()
                            }
                            .navigationTitle(rec.toolType.uppercased())
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(rec.title).font(.headline).lineLimit(1)
                                Text(rec.summary.isEmpty ? rec.markdownResult : rec.summary)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(2)
                            }
                        }
                    }
                    .onDelete { offsets in
                        for idx in offsets {
                            store.softDeleteRecord(id: filtered[idx].id)
                        }
                    }
                }
            }
            .searchable(text: $searchText, prompt: "搜索公文、问答与笔记")
            .navigationTitle("万事屋记录")
        }
    }
}

struct IOSVisionView: View {
    @Bindable var store: YorozuyaStore
    @State private var selectedPhoto: PhotosPickerItem?
    @State private var imageData: Data?
    @State private var ocrText = ""
    @State private var resultMarkdown = ""
    @State private var selectedPresetId = "official-doc-bill"
    @State private var isBusy = false
    @State private var errorMsg: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("选择照片或截屏（Apple Vision 端侧零体积 OCR）") {
                    PhotosPicker(selection: $selectedPhoto, matching: .images) {
                        Label("从相册选择照片 / 截屏", systemImage: "photo.on.rectangle.angled")
                    }
                    .onChange(of: selectedPhoto) { _, item in
                        Task {
                            guard let data = try? await item?.loadTransferable(type: Data.self) else { return }
                            imageData = data
                            if let ui = UIImage(data: data), let cg = ui.cgImage {
                                ocrText = (try? await VisionOcrEngine.recognizeText(from: cg)) ?? ""
                            }
                        }
                    }
                    if let data = imageData, let ui = UIImage(data: data) {
                        Image(uiImage: ui)
                            .resizable()
                            .scaledToFit()
                            .frame(maxHeight: 200)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                }

                if !ocrText.isEmpty {
                    Section("端侧 Vision OCR 提取文字") {
                        Text(ocrText).font(.caption).textSelection(.enabled)
                    }
                }

                Section("场景预设（SSOT）") {
                    Picker("场景", selection: $selectedPresetId) {
                        ForEach(store.builtinPresets.filter { $0.supportedTools.contains("vision") }) { p in
                            Text(p.title).tag(p.id)
                        }
                    }
                    Button {
                        Task { await runAnalysis() }
                    } label: {
                        HStack {
                            Spacer()
                            Text(isBusy ? "正在流式解读..." : "开始 AI 解读")
                                .fontWeight(.semibold)
                            Spacer()
                        }
                    }
                    .disabled(imageData == nil || isBusy)
                }

                if let errorMsg {
                    Section { Text(errorMsg).foregroundStyle(.red).font(.caption) }
                }

                if !resultMarkdown.isEmpty {
                    Section("解读结果") {
                        Text(resultMarkdown).textSelection(.enabled)
                    }
                }
            }
            .navigationTitle("识图解读")
        }
    }

    private func runAnalysis() async {
        guard let imageData, let provider = store.defaultProvider else {
            errorMsg = "请先在设置中添加 AI 供应商"
            return
        }
        errorMsg = nil
        isBusy = true
        resultMarkdown = ""
        defer { isBusy = false }

        let preset = store.builtinPresets.first(where: { $0.id == selectedPresetId })
        let client = YorozuyaAiClient()
        let attachment = AiImageAttachment(mimeType: "image/jpeg", base64Data: imageData.base64EncodedString())
        let userText = preset?.userPromptTemplate.replacingOccurrences(of: "{{userNote}}", with: "") ?? "请解读这张图片"

        do {
            for try await delta in client.streamCompletion(
                provider: provider,
                apiKey: store.apiKey(for: provider),
                systemPrompt: preset?.systemPrompt,
                messages: [AiChatMessage(role: "user", text: userText, images: [attachment])]
            ) {
                resultMarkdown += delta
            }
            store.addRecord(
                RecordItem(
                    toolType: "vision",
                    title: "\(preset?.title ?? "识图解读") · iOS",
                    summary: String(resultMarkdown.prefix(120)),
                    presetId: preset?.id,
                    markdownResult: resultMarkdown,
                    tags: [preset?.category ?? "vision"]
                )
            )
        } catch {
            errorMsg = error.localizedDescription
        }
    }
}

struct IOSAskView: View {
    @Bindable var store: YorozuyaStore
    @State private var question = ""
    @State private var answer = ""
    @State private var isSending = false
    @State private var errorMsg: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if let errorMsg {
                            Text(errorMsg).font(.caption).foregroundStyle(.red)
                        }
                        if !answer.isEmpty {
                            Text(answer)
                                .padding()
                                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
                                .textSelection(.enabled)
                        } else {
                            ContentUnavailableView(
                                "万事问",
                                systemImage: "sparkles",
                                description: Text("关于在日生活、役所手续、医疗、租房与交通的任意问题，自动保存并 E2EE 同步。")
                            )
                        }
                    }
                    .padding()
                }
                HStack(spacing: 8) {
                    TextField("输入你的问题...", text: $question)
                        .textFieldStyle(.roundedBorder)
                    Button("发送") {
                        Task { await send() }
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(question.trimmingCharacters(in: .whitespaces).isEmpty || isSending)
                }
                .padding()
                .background(.bar)
            }
            .navigationTitle("万事问")
        }
    }

    private func send() async {
        let q = question.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty, let provider = store.defaultProvider else {
            errorMsg = "请先在设置中添加 AI 供应商"
            return
        }
        errorMsg = nil
        isSending = true
        answer = ""
        question = ""
        defer { isSending = false }

        do {
            let client = YorozuyaAiClient()
            for try await delta in client.streamCompletion(
                provider: provider,
                apiKey: store.apiKey(for: provider),
                systemPrompt: "你是 Yorozuya 万事屋的在日生活助手，请用简洁清晰的简体中文回答并按需附礼貌日语。",
                messages: [AiChatMessage(role: "user", text: q)]
            ) {
                answer += delta
            }
            store.addRecord(
                RecordItem(
                    toolType: "ask",
                    title: String(q.prefix(40)),
                    summary: String(answer.prefix(120)),
                    markdownResult: answer,
                    tags: ["ask"]
                )
            )
        } catch {
            errorMsg = error.localizedDescription
        }
    }
}

struct IOSVaultView: View {
    @Bindable var store: YorozuyaStore
    @State private var unlocked = false

    var body: some View {
        NavigationStack {
            Group {
                if !unlocked {
                    VStack(spacing: 16) {
                        Image(systemName: "faceid")
                            .font(.system(size: 48))
                            .foregroundStyle(YorozuyaPalette.amberAccent)
                        Text("证件夹与日本地址夹已受 Face ID 保护")
                            .font(.headline)
                        Button("解锁查看") {
                            authenticate()
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    .padding()
                } else {
                    List {
                        ForEach(store.activeVaultItems) { item in
                            Section(item.title) {
                                ForEach(item.fields) { field in
                                    HStack {
                                        VStack(alignment: .leading) {
                                            Text(field.label).font(.caption).foregroundStyle(.secondary)
                                            Text(field.value).font(.body.monospaced())
                                        }
                                        Spacer()
                                        Button {
                                            UIPasteboard.general.string = field.value
                                        } label: {
                                            Image(systemName: "doc.on.doc")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("证件与地址夹")
            .toolbar {
                if unlocked {
                    Button("锁定") { unlocked = false }
                }
            }
        }
    }

    private func authenticate() {
        let context = LAContext()
        var err: NSError?
        if context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) {
            context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "解锁 Yorozuya 证件夹") { ok, _ in
                Task { @MainActor in
                    unlocked = ok
                }
            }
        } else {
            unlocked = true
        }
    }
}

struct IOSPocketView: View {
    @State private var amountText = "5500"
    @State private var yearText = "2026"
    @State private var selectedCard: CommunicationCardItem?

    var body: some View {
        NavigationStack {
            List {
                Section("大字亮屏沟通卡（点击展示）") {
                    ForEach(PocketCalculators.communicationCards) { card in
                        Button {
                            selectedCard = card
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(card.titleZh).font(.caption.bold()).foregroundStyle(YorozuyaPalette.amberAccent)
                                Text(card.japaneseText).foregroundStyle(.primary)
                            }
                        }
                    }
                }

                Section("日本消费税速算（10%）") {
                    TextField("日元金额", text: $amountText).keyboardType(.decimalPad)
                    let tax = PocketCalculators.calculateJapanTax(amount: Double(amountText) ?? 0)
                    Text("含税总价：¥\(tax.totalWithTax)（税额 ¥\(tax.taxAmount)）· \(tax.taxFreeEligible ? "已达免税门槛" : "未满 ¥5,000")")
                        .font(.subheadline)
                }

                Section("和历换算") {
                    TextField("西历年份", text: $yearText).keyboardType(.numberPad)
                    if let era = PocketCalculators.gregorianToEra(Int(yearText) ?? 2026) {
                        Text("\(era.gregorianYear)年 = \(era.displayJa)（\(era.eraCode)\(era.eraYear)）")
                    }
                }

                Section("在日应急电话") {
                    ForEach(PocketCalculators.emergencyContacts) { c in
                        HStack {
                            VStack(alignment: .leading) {
                                Text(c.titleZh).font(.subheadline.bold())
                                Text(c.description).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Text(c.number).font(.headline.monospaced()).foregroundStyle(YorozuyaPalette.vermilionAccent)
                        }
                    }
                }
            }
            .navigationTitle("离线工具箱")
            .sheet(item: $selectedCard) { card in
                VStack(spacing: 20) {
                    Text(card.titleZh).font(.headline).foregroundStyle(YorozuyaPalette.vermilionAccent)
                    Text(card.japaneseText).font(.largeTitle.bold()).multilineTextAlignment(.center)
                    Text(card.furiganaHint).font(.title3).foregroundStyle(.secondary).multilineTextAlignment(.center)
                }
                .padding(32)
            }
        }
    }
}

struct IOSSettingsView: View {
    @Bindable var store: YorozuyaStore
    @State private var name = "OpenAI"
    @State private var baseUrl = "https://api.openai.com/v1"
    @State private var model = "gpt-4o-mini"
    @State private var apiKey = ""
    @State private var recoveryInput = ""

    var body: some View {
        NavigationStack {
            Form {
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
                    Toggle("通过 iCloud Keychain 与 Mac 共享主密钥", isOn: $store.iCloudKeychainEnabled)
                    if let key = store.currentRecoveryKey() {
                        Text(key).font(.caption.monospaced()).textSelection(.enabled)
                    }
                    Button("生成新的 E2EE 主密钥") {
                        _ = try? store.generateNewSyncKey()
                    }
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
            .navigationTitle("设置")
        }
    }
}
