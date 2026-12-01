package com.fongmi.android.tv.bean;

import com.fongmi.android.tv.testutil.SourcePaths;

import org.junit.Test;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BuiltinHlsRuleFixtureTest {

    @Test
    public void builtinPackageParsesAndContainsNoExperimentalInterceptionRules() throws Exception {
        // 经 SourcePaths 读资产：这是纯行为测试（真实解析 JSON），不锁源码文本。
        HlsRulePackage rulePackage = HlsRulePackage.parse(
                SourcePaths.read("app/src/main/assets/rules/hls_rules.json"));

        assertEquals(2, rulePackage.getSchemaVersion());
        assertEquals("webhtv-builtin-hls", rulePackage.getPackageId());
        assertEquals(1, rulePackage.getVersion());
        assertTrue(rulePackage.getRules().isEmpty());
    }
}
