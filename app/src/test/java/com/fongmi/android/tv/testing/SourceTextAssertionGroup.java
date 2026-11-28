package com.fongmi.android.tv.testing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 把大量同质的源码文本断言聚合成少量 @Test 入口（方案 §2.9.4 的 C 类处置）。
 *
 * <p>Gate T5 要求用例数 132 → ≤15 而 passed_floor 不能降：逐条删会丢不变量，逐条留不动用例数，
 * 聚合是唯一同时满足两条的做法。
 *
 * <p>run() 只记录失败、整组跑完再 assertAllPassed()，因为一失败就抛会让同组后续原用例被跳过，
 * 覆盖率会悄悄下降；汇总消息带原用例名，定位能力不丢。
 *
 * <p><b>为什么需要 {@link #assertFailureInventory(int, String)}：</b>聚合的代价是失败条数在
 * 门禁视野里塌缩——18 条失效断言在 JUnit 里只表现为 2 条聚合失败。更糟的是「塌缩」是**静默**的：
 * 一组里到底是 2 条还是 18 条坏了，聚合器原先自己也不知道，更不会报。这等于门禁对
 * 「债变多了」毫无感知。所以每组必须声明自己**预期**失败的原用例名清单，条数与清单
 * 一旦与实测不符就红——债只减不增这条纪律才真正落到聚合组上。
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

    /**
     * 声明本组「已知会失败」的原用例，并在实测条数不符时立刻红。
     *
     * <p>三种不符都算红，因为它们都意味着债的账目与实测脱节：
     * <ul>
     *   <li><b>实测多于清单</b>：新坏了断言却没登记 —— 债在无声增长；</li>
     *   <li><b>实测少于清单</b>：清单里的某条已经修好，但清单没同步 —— 清单会烂成永久豁免；</li>
     *   <li><b>清单内部重复</b>：同一原用例登记两次，会虚增预期条数、掩盖真实增量。</li>
     * </ul>
     *
     * <p>修好一条就把名字从清单里删掉，红的那次会逼你同步——这正是要的效果。
     *
     * @param expectedCount 清单声明的条数（独立于清单本身，用来抓「清单被整体替换」
     *                      这种条数不变但内容变了的腐化）
     * @param known        已知会失败的原用例名，允许为空表示「本组应当全绿」
     */
    protected void assertFailureInventory(int expectedCount, String... known) {
        List<String> observed = observedFailureNames();
        List<String> declared = new ArrayList<>();
        if (known != null) Collections.addAll(declared, known);

        List<String> problems = new ArrayList<>();
        if (declared.size() != expectedCount) {
            problems.add("清单条数 " + declared.size() + " 与声明的 expectedCount "
                    + expectedCount + " 不符");
        }

        List<String> uniqueDeclared = new ArrayList<>();
        for (String name : declared) {
            if (uniqueDeclared.contains(name)) {
                problems.add("清单里重复登记了 " + name);
            } else {
                uniqueDeclared.add(name);
            }
        }

        for (String name : observed) {
            if (!uniqueDeclared.contains(name)) {
                problems.add("新增失败（未登记）: " + name);
            }
        }
        for (String name : uniqueDeclared) {
            if (!observed.contains(name)) {
                problems.add("清单项已不再失败，请从清单删除: " + name);
            }
        }

        if (problems.isEmpty()) return;
        StringBuilder builder = new StringBuilder();
        builder.append("已知失败清单与实测不符（债务账目失效）：");
        for (String problem : problems) builder.append("\n  - ").append(problem);
        builder.append("\n实测失败 ").append(observed.size()).append(" 条，清单 ").append(declared.size()).append(" 条。");
        builder.append("\n实测明细：");
        for (String failure : currentFailures()) builder.append("\n  ").append(failure);
        throw new AssertionError(builder.toString());
    }

    /** 从本次记录里取出原用例名（去掉消息体，只留 [name] 前缀）。 */
    private List<String> observedFailureNames() {
        List<String> names = new ArrayList<>();
        if (failures == null) return names;
        for (String failure : failures) {
            int close = failure.indexOf(']');
            names.add(close > 1 ? failure.substring(1, close) : failure);
        }
        return names;
    }

    private List<String> currentFailures() {
        return failures == null ? Collections.<String>emptyList() : failures;
    }

    protected interface CheckedRunnable {
        void run() throws Exception;
    }
}
