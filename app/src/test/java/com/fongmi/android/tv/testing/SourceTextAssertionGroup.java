package com.fongmi.android.tv.testing;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** 把大量同质的源码文本断言聚合成少量 @Test 入口（方案 §2.9.4 的 C 类处置）。
 *
 * <p>Gate T5 要求用例数 132 → ≤15 而 passed_floor 不能降：逐条删会丢不变量，逐条留不动用例数，
 * 聚合是唯一同时满足两条的做法。
 *
 * <p>run() 只记录失败、整组跑完再 assertAllPassed()，因为一失败就抛会让同组后续原用例被跳过，
 * 覆盖率会悄悄下降；汇总消息带原用例名，定位能力不丢。
 */
public abstract class SourceTextAssertionGroup {

    private List<String> failures;

    /** 每组开始前清空，避免上一组的失败泄漏到本组。 */
    protected void resetFailures() {
        failures = null;
    }

    /** 跑一条原用例并把失败记下来；不抛，保证同组后续用例继续执行。 */
    protected void run(String originalName, CheckedRunnable body) {
        try {
            body.run();
        } catch (AssertionError | Exception e) {
            if (failures == null) failures = new ArrayList<>();
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            failures.add("[" + originalName + "] " + message);
        }
    }

    /** 整组跑完后统一判定；有任何失败就带着全部原用例名一起报出。 */
    protected void assertAllPassed() {
        if (failures == null || failures.isEmpty()) return;
        StringBuilder builder = new StringBuilder();
        builder.append(failures.size()).append(" 条原用例失败：");
        for (String failure : failures) builder.append("\n  ").append(failure);
        throw new AssertionError(builder.toString());
    }

    protected interface CheckedRunnable {
        void run() throws Exception;
    }
}
