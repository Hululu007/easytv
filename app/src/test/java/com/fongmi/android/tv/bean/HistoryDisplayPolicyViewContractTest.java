package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * {@link HistoryDisplayPolicy.View} 的契约：身份名与原存储键恒等，且接口不泄漏写入面。
 */
public class HistoryDisplayPolicyViewContractTest {

    @Test
    public void identityReturnsTheFrozenPrimaryKeyVerbatim() {
        History item = new History();
        item.setKey("history:cid:42:abc");

        assertEquals("key 是 @PrimaryKey，格式冻结；identity() 必须逐字返回它",
                item.getKey(), item.identity());
        assertEquals("history:cid:42:abc", item.identity());
    }

    @Test
    public void identityTracksEveryKeyWrite() {
        History item = new History();
        item.setKey("first");
        assertEquals("first", item.identity());
        item.setKey("second");
        assertEquals("identity() 必须跟着 setKey 变，不能缓存", "second", item.identity());
    }

    @Test
    public void viewExposesNoSettersAndNoStaticMembers() {
        for (Method method : HistoryDisplayPolicy.View.class.getDeclaredMethods()) {
            String name = method.getName();
            assertFalse("接口里不得出现 setter: " + name, name.startsWith("set"));
            assertTrue("接口里不得出现 static 方法: " + name,
                    !Modifier.isStatic(method.getModifiers()));
        }
    }

    @Test
    public void getKeyStaysOnTheConcreteClassButOutOfTheContract() throws Exception {
        assertTrue("DAO/绑定代码仍在用 getKey()，它必须留在 History 上",
                History.class.getMethod("getKey") != null);
        boolean declared = false;
        for (Method method : HistoryDisplayPolicy.View.class.getDeclaredMethods()) {
            if ("getKey".equals(method.getName())) declared = true;
        }
        assertFalse("getKey() 是存储细节，不得进入消费契约", declared);
    }
}
