package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * {@link HistoryView} 的契约：身份名与原存储键恒等，且接口不泄漏写入面。
 */
public class HistoryViewContractTest {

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
        for (Method method : HistoryView.class.getDeclaredMethods()) {
            String name = method.getName();
            assertFalse("接口里不得出现 setter: " + name, name.startsWith("set"));
            assertTrue("接口里不得出现静态方法: " + name,
                    !Modifier.isStatic(method.getModifiers()));
        }
    }

    @Test
    public void getKeyStaysOnTheConcreteClassButOutOfTheContract() throws Exception {
        assertNotNull("DAO/绑定代码仍在用 getKey()，它必须留在 History 上",
                History.class.getMethod("getKey"));
        boolean declared = false;
        for (Method method : HistoryView.class.getDeclaredMethods()) {
            if ("getKey".equals(method.getName())) declared = true;
        }
        assertFalse("getKey() 是存储细节，不得进入消费契约", declared);
    }

    /**
     * 接口与实体的赋值关系是第二批（35 个调用点迁移）的地基：
     * 只要这一行编译不过，任何 {@code List<History>} → {@code List<? extends HistoryView>}
     * 的收窄都会在调用点炸开。用反射把「能赋值」锁在测试里，而不是靠注释承诺。
     */
    @Test
    public void historyIsAssignableToTheView() {
        HistoryView view = new History();
        assertNotNull(view);

        History item = new History();
        item.setKey("assignable");
        HistoryView widened = item;
        assertTrue("History 必须实现 HistoryView", widened instanceof HistoryView);
        assertEquals(item.getKey(), widened.identity());
    }
}
