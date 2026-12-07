package dev.yorozuya.app.tools.pocket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketToolAiAssistEngineTest {

    private val sampleFields = listOf(
        AssistFieldSchema("nameKanji", "姓名", currentValue = "林 悠真"),
        AssistFieldSchema("nameKatakana", "片假名", currentValue = ""),
        AssistFieldSchema("postalCode", "邮编", currentValue = "155-0031"),
        AssistFieldSchema("material", "材质", currentValue = "塑料", options = listOf("塑料", "陶瓷/玻璃", "金属/喷雾罐")),
    )

    @Test
    fun isLocalEndpoint_detectsLoopbackAndLan() {
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://127.0.0.1:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://localhost:8080/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://192.168.1.24:1234/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://10.0.0.8:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://172.16.2.5:11434/v1"))
        assertTrue(PocketToolAiAssistEngine.isLocalEndpoint("http://macbook.local:11434/v1"))

        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint("https://api.openai.com/v1"))
        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint("https://generativelanguage.googleapis.com"))
        assertFalse(PocketToolAiAssistEngine.isLocalEndpoint(""))
    }

    @Test
    fun parseFillResponse_parsesPatchesFiltersUnchangedAndNormalizesOptions() {
        val raw = """
            ```json
            {
              "patches": [
                {"key": "nameKatakana", "value": "リン ユウマ", "tag": "自动注音", "reason": "补全全角片假名"},
                {"key": "postalCode", "value": "155-0031", "tag": "不变"},
                {"key": "material", "value": "陶瓷", "tag": "选胶囊"},
                {"key": "unknownKey", "value": "ignored"}
              ]
            }
            ```
        """.trimIndent()

        val result = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields).getOrThrow()
        assertEquals(2, result.size)
        assertEquals("nameKatakana", result[0].key)
        assertEquals("リン ユウマ", result[0].newValue)
        assertEquals("自动注音", result[0].tag)
        assertEquals("material", result[1].key)
        assertEquals("陶瓷/玻璃", result[1].newValue)
    }

    @Test
    fun parseFillResponse_supportsFlatJsonFromSmallLocalModels() {
        val raw = """{"nameKatakana": "リン ユウマ", "postalCode": "163-1001"}"""
        val result = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields).getOrThrow()
        assertEquals(2, result.size)
        assertEquals("163-1001", result.first { it.key == "postalCode" }.newValue)
    }

    @Test
    fun parseReviewResponse_extractsSeverityAndSuggestedFix() {
        val raw = """
            {
              "score": "建议修正",
              "summary": "发现 1 项片假名缺失与 1 项格式提示。",
              "findings": [
                {
                  "key": "nameKatakana",
                  "severity": "error",
                  "message": "尚未填写全角片假名姓名",
                  "suggestedValue": "リン ユウマ"
                },
                {
                  "key": "postalCode",
                  "severity": "ok",
                  "message": "邮编格式正确",
                  "suggestedValue": "155-0031"
                }
              ]
            }
        """.trimIndent()

        val report = PocketToolAiAssistEngine.parseReviewResponse(raw, sampleFields).getOrThrow()
        assertEquals("建议修正", report.scoreLabel)
        assertEquals(2, report.findings.size)
        assertEquals(ReviewSeverity.ERROR, report.findings[0].severity)
        assertEquals("リン ユウマ", report.findings[0].suggestedValue)
        // 与当前值相同时不返回多余的一键修正建议
        assertEquals(ReviewSeverity.OK, report.findings[1].severity)
        assertNull(report.findings[1].suggestedValue)
    }

    @Test
    fun resolvedAddressProfiles_preservesSelfAndSupportsMultipleContactsAndFields() {
        val partner = AddressProfile(
            id = "partner_1",
            name = "伴侣",
            avatarLabel = "家",
            relation = "家人",
            card = PersonalAddressCard(nameKanji = "林 奈绪", nameKatakana = "リン ナオ", phone = "080-0000-7788"),
            extraFields = listOf(
                AddressProfileField("f1", AddressFieldKind.ADDRESS, "公司", "〒150-0002 東京都渋谷区渋谷2-21-1"),
                AddressProfileField("f2", AddressFieldKind.CUSTOM, "门禁", "302呼出"),
            ),
        )
        val selfWithExtras = AddressProfile(
            id = AddressProfile.SELF_ID,
            name = "林 悠真",
            isSelf = true,
            extraFields = listOf(AddressProfileField("s1", AddressFieldKind.PHONE, "国内手机", "+86 138-0000-0000")),
        )
        val cfg = PocketToolsConfig(
            personalCard = PersonalAddressCard(nameKanji = "林 悠真", addressJa = "東京都世田谷区北沢2-14-8"),
            addressProfiles = listOf(partner, selfWithExtras),
        )

        val resolved = cfg.resolvedAddressProfiles()
        assertEquals(2, resolved.size)
        assertTrue(resolved[0].isSelf)
        assertEquals(AddressProfile.SELF_ID, resolved[0].id)
        assertEquals("東京都世田谷区北沢2-14-8", resolved[0].card.addressJa)
        assertEquals(1, resolved[0].extraFields.size)
        assertEquals("partner_1", resolved[1].id)
        assertEquals(2, resolved[1].extraFields.size)
    }

    @Test
    fun parseFillResponse_supportsDynamicNewFieldsWhenEnabled() {
        val raw = """
            {
              "patches": [
                {"key": "postalCode", "value": "150-0002", "tag": "反查邮编"},
                {"key": "new_1", "label": "公司名称", "kind": "custom", "value": "桜テック株式会社", "tag": "新增字段"},
                {"key": "new_2", "label": "门禁密码", "kind": "custom", "value": "8801#", "tag": "新增字段"},
                {"key": "unknownKey", "value": "ignored"}
              ]
            }
        """.trimIndent()

        val disabled = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields, allowNewFields = false).getOrThrow()
        assertEquals(1, disabled.size)

        val enabled = PocketToolAiAssistEngine.parseFillResponse(raw, sampleFields, allowNewFields = true).getOrThrow()
        assertEquals(3, enabled.size)
        assertFalse(enabled[0].isNewField)
        assertTrue(enabled[1].isNewField)
        assertEquals("公司名称", enabled[1].label)
        assertEquals("桜テック株式会社", enabled[1].newValue)
        assertTrue(enabled[2].isNewField)
        assertEquals("门禁密码", enabled[2].label)
    }

    @Test
    fun buildNewAddressProfileFromPatches_infersCompanyRoleAndPreservesExtras() {
        val patches = listOf(
            FieldPatchProposal("postalCode", "邮编", "155-0031", "150-0002", "反查邮编"),
            FieldPatchProposal("addressJa", "日文住址", "", "東京都渋谷区渋谷2-1-1", "格式化"),
            FieldPatchProposal("buildingJa", "建筑", "", "渋谷ヒルズ 8階", "地址补充"),
            FieldPatchProposal("new_1", "公司名称", "", "桜テック株式会社", "新增字段", isNewField = true, newFieldKind = "custom"),
            FieldPatchProposal("new_2", "门禁密码", "", "8801#", "新增字段", isNewField = true, newFieldKind = "custom"),
        )

        val created = PocketToolAiAssistEngine.buildNewAddressProfileFromPatches(
            patches = patches,
            id = "prof_test_1",
            baseTimestamp = 1000L,
        )
        assertEquals("prof_test_1", created.id)
        assertEquals("司", created.avatarLabel)
        assertEquals("公司", created.relation)
        assertEquals("桜テック株式会社", created.name)
        assertEquals("150-0002", created.card.postalCode)
        assertEquals("東京都渋谷区渋谷2-1-1", created.card.addressJa)
        assertEquals("渋谷ヒルズ 8階", created.card.buildingJa)
        // 公司名称已提升为主名称，不重复放进 extraFields；门禁密码保留在 extraFields
        assertEquals(1, created.extraFields.size)
        assertEquals("门禁密码", created.extraFields[0].tag)
        assertEquals("8801#", created.extraFields[0].value)
    }

    @Test
    fun buildAppendedExtraFieldsFromPatches_combinesAddressWithoutOverwritingPrimary() {
        val patches = listOf(
            FieldPatchProposal("postalCode", "邮编", "155-0031", "150-0002"),
            FieldPatchProposal("addressJa", "日文住址", "", "東京都渋谷区渋谷2-1-1"),
            FieldPatchProposal("buildingJa", "建筑", "", "渋谷ヒルズ 8階"),
            FieldPatchProposal("phone", "电话", "", "03-0000-1234"),
            FieldPatchProposal("new_1", "公司名称", "", "桜テック株式会社", isNewField = true, newFieldKind = "custom"),
        )

        val appended = PocketToolAiAssistEngine.buildAppendedExtraFieldsFromPatches(patches, baseTimestamp = 2000L)
        assertEquals(3, appended.size)
        assertEquals(AddressFieldKind.ADDRESS, appended[0].kind)
        assertEquals("公司", appended[0].tag)
        assertEquals("〒150-0002 東京都渋谷区渋谷2-1-1 渋谷ヒルズ 8階", appended[0].value)
        assertEquals(AddressFieldKind.PHONE, appended[1].kind)
        assertEquals("03-0000-1234", appended[1].value)
        assertEquals(AddressFieldKind.CUSTOM, appended[2].kind)
        assertEquals("公司名称", appended[2].tag)
        assertEquals("桜テック株式会社", appended[2].value)
    }
}
