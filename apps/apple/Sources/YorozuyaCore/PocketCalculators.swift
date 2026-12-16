import Foundation

public struct JapanTaxResult: Sendable, Equatable {
    public let baseAmount: Int
    public let taxAmount: Int
    public let totalWithTax: Int
    public let taxFreeEligible: Bool
}

public struct EraResult: Sendable, Equatable {
    public let gregorianYear: Int
    public let eraName: String
    public let eraCode: String
    public let eraYear: Int
    public let displayJa: String
}

public struct AreaResult: Sendable, Equatable {
    public let sqm: Double
    public let tsubo: Double
    public let tatamiEdo: Double
}

public struct CommunicationCardItem: Sendable, Identifiable, Hashable {
    public let id: String
    public let category: String
    public let titleZh: String
    public let japaneseText: String
    public let furiganaHint: String
}

public struct EmergencyContactItem: Sendable, Identifiable, Hashable {
    public var id: String { number }
    public let number: String
    public let titleZh: String
    public let description: String
}

public enum PocketCalculators {
    public static func calculateJapanTax(
        amount: Double,
        rate: Double = 0.10,
        isTaxIncluded: Bool = false
    ) -> JapanTaxResult {
        let safe = amount.isFinite && amount > 0 ? amount : 0
        if isTaxIncluded {
            let base = Int((safe / (1.0 + rate)).rounded())
            let total = Int(safe.rounded())
            return JapanTaxResult(
                baseAmount: base,
                taxAmount: total - base,
                totalWithTax: total,
                taxFreeEligible: base >= 5000
            )
        }
        let base = Int(safe.rounded())
        let tax = Int((safe * rate).rounded())
        return JapanTaxResult(
            baseAmount: base,
            taxAmount: tax,
            totalWithTax: base + tax,
            taxFreeEligible: base >= 5000
        )
    }

    public static func gregorianToEra(_ year: Int) -> EraResult? {
        let eras: [(String, String, Int)] = [
            ("令和", "R", 2019),
            ("平成", "H", 1989),
            ("昭和", "S", 1926),
            ("大正", "T", 1912),
            ("明治", "M", 1868),
        ]
        for (name, code, start) in eras where year >= start {
            let eraYear = year - start + 1
            let display = "\(name)\(eraYear == 1 ? "元" : "\(eraYear)")年"
            return EraResult(
                gregorianYear: year,
                eraName: name,
                eraCode: code,
                eraYear: eraYear,
                displayJa: display
            )
        }
        return nil
    }

    public static func convertArea(sqm: Double) -> AreaResult {
        let safe = sqm.isFinite && sqm >= 0 ? sqm : 0
        return AreaResult(
            sqm: (safe * 100).rounded() / 100,
            tsubo: ((safe / 3.305785) * 100).rounded() / 100,
            tatamiEdo: ((safe / 1.548) * 100).rounded() / 100
        )
    }

    public static let communicationCards: [CommunicationCardItem] = [
        CommunicationCardItem(
            id: "card-no-raw",
            category: "dietary",
            titleZh: "不吃生食 / 请做熟",
            japaneseText: "生ものは食べられません。よく火を通してください。",
            furiganaHint: "なまものは たべられません。よく ひを とおして ください。"
        ),
        CommunicationCardItem(
            id: "card-konbini",
            category: "konbini",
            titleZh: "需要购物袋并加热",
            japaneseText: "袋を一枚ください。あと、お弁当を温めてください。",
            furiganaHint: "ふくろを いちまい ください。あと、おべんとうを あたためて ください。"
        ),
        CommunicationCardItem(
            id: "card-tax-free",
            category: "daily",
            titleZh: "请问可以免税吗？",
            japaneseText: "免税（Tax-Free）の手続きをお願いできますか？",
            furiganaHint: "めんぜいの てつづきを おねがい できますか？"
        ),
        CommunicationCardItem(
            id: "card-slow",
            category: "daily",
            titleZh: "请说慢一点",
            japaneseText: "日本語があまり得意ではないので、もう少しゆっくり話していただけますか？",
            furiganaHint: "にほんごが あまり とくいではないので、もうすこし ゆっくり はなして いただけますか？"
        ),
        CommunicationCardItem(
            id: "card-allergy",
            category: "medical",
            titleZh: "药物/食物过敏提醒",
            japaneseText: "アレルギーがあります。成分を確認させてください。",
            furiganaHint: "あれるぎーが あります。せいぶんを かくにんさせて ください。"
        ),
    ]

    public static let emergencyContacts: [EmergencyContactItem] = [
        EmergencyContactItem(number: "110", titleZh: "报警（警察）", description: "交通事故、失窃、紧急治安求助"),
        EmergencyContactItem(number: "119", titleZh: "急救 / 火警", description: "突发重病、受伤、火灾救援"),
        EmergencyContactItem(number: "#7119", titleZh: "急救安心咨询", description: "不确定是否需要叫救护车时 24h 咨询"),
        EmergencyContactItem(number: "#9110", titleZh: "警察非紧急咨询", description: "非紧急纠纷、防诈骗咨询"),
        EmergencyContactItem(number: "050-3816-2787", titleZh: "观光厅多语言热线", description: "24 小时中文/英文旅行与灾害应急支援"),
    ]
}
