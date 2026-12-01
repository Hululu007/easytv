package com.fongmi.android.tv.ui.dialog;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WebHomeThemeDialogTest {

    @Test
    public void remoteConfirmationIsRequiredUntilTheExactUrlWasTrustedLocally() {
        assertTrue(WebHomeThemeDialog.requiresRemoteConfirmation("",
                "https://theme.example/one"));
        assertTrue(WebHomeThemeDialog.requiresRemoteConfirmation("https://theme.example/one",
                "https://theme.example/two"));
        assertFalse(WebHomeThemeDialog.requiresRemoteConfirmation("https://theme.example/one",
                " https://theme.example/one "));
    }
}

// 「远端 manifest 受控恢复」那组源码文本断言已删除（ADR-0027 A 类迁移的后续批次）：
// 它锁的三件事——WebThemeManifestRollback.action/apply 的接线、RefreshEvent.home() 的刷新、
// 以及恢复按钮的文案资源——分别由 app/src/test/java/com/fongmi/android/tv/web/
// WebThemeManifestRollbackTest.java 的行为断言 与 布局/资源本身的编译期约束保证。
// 保留上面那条 requiresRemoteConfirmation 的行为断言，它才是本类独有的语义。
