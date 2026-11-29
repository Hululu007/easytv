package com.fongmi.android.tv.history;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GlobalHistoryResumeSourceTest {

    @Test
    public void stageOneCrossConfigOriginRoutePrecedesTheExistingCurrentMatcher() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");
        int start = source.indexOf("public static void open(Activity activity, History history)");
        int end = source.indexOf("public static void fallbackToCurrent", start);
        assertTrue("shared history entry must retain its explicit original record", start >= 0 && end > start);
        String open = source.substring(start, end);
        int origin = open.indexOf("routeOriginHistory(activity, history)");
        int fallback = open.lastIndexOf("fallbackToCurrent(activity, history)");
        assertFalse("the origin route must not be gated by the system version; only parsing that needs WebView is",
                open.contains("android.os.Build.VERSION.SDK_INT < 28"));
        assertFalse("older systems must not silently degrade to current-source matching", open.contains("保留原有当前源匹配策略"));
        assertTrue("supported-platform original source attempt precedes business-failure matching", origin >= 0 && fallback > origin);
        assertTrue("launching original playback returns before current matching", open.substring(origin, fallback).contains("return;"));
        assertFalse("the coordinator must not temporarily switch the current config", open.contains("VodConfig.selectConfig("));
        assertFalse(open.contains("VodConfig.load("));
        assertFalse("no direct search may run before the origin attempt", open.contains("HistorySourceResolver.resolveAuto("));
    }

    @Test
    public void allNativeHistoryEntriesUseTheSharedCoordinator() throws Exception {
        // 4.6-c6 把两侧 HistoryActivity 合并成 main 里的单个运行期分派类，
        // 所以这里只需要断言一次，而不是按 flavour 各断言一遍。
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryActivity.java", "HistoryResumeCoordinator.open(this, item)");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/HomeActivityTv.java", "HistoryResumeCoordinator.open(this, item)");
    }

    @Test
    public void bothPlayersAcceptExplicitCrossConfigResumeHistory() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            assertTrue(source.contains("EXTRA_RESUME_HISTORY_CID"));
            assertTrue(source.contains("EXTRA_RESUME_HISTORY_KEY"));
            assertTrue(source.contains("startFromResolvedHistory"));
            assertTrue(source.contains("resumeHistory.forPlaybackKey(getHistoryKey(), VodConfig.getCid())"));
        }
    }

    @Test
    public void directHistoryLaunchPinsClickedRecordAcrossLateTmdbMatch() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            int reloadStart = source.indexOf("private boolean reloadHistoryAfterTmdbMatch(TmdbItem matched)");
            int reloadEnd = source.indexOf("private void resumeHistoryAfterTmdbMatch", reloadStart);
            String reload = source.substring(reloadStart, reloadEnd);

            assertTrue(mode + " history launch must pass the exact clicked record", source.contains("item.getEpisodeUrl(), item)"));
            assertTrue(mode + " history launch must preserve the source config id", source.contains("intent.putExtra(EXTRA_RESUME_HISTORY_CID, resumeHistory.getCid())"));
            assertTrue(mode + " history launch must preserve the seasonal source reference", source.contains("intent.putExtra(EXTRA_RESUME_HISTORY_KEY, HistoryResumePayload.encode(resumeHistory))"));
            assertTrue(mode + " late TMDB matching must not replace an explicit history selection", reload.contains("hasIntentResumeHistory()"));
            assertFalse(mode + " plain resume requests must still allow late TMDB matching", reload.contains("isResumeFromHistory()"));
        }
    }

    @Test
    public void standaloneDetailHistoryKeepsTheClickedEpisodeIdentity() throws Exception {
        String detail = read("app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java");

        assertTrue(detail.contains("public static void startFromHistory(Activity activity, History item)"));
        assertTrue(detail.contains("public static void startFromResolvedHistory(Activity activity, History source, Vod target, Flag flag, Episode episode)"));
        assertTrue(detail.contains("resumeHistory = getIntentResumeHistory();"));
        assertTrue(detail.contains("resumeHistory.forPlaybackKey(getHistoryKey(), VodConfig.getCid())"));
        assertTrue(detail.contains("isResumeFromHistory() ? getIntentResumeHistory() : null"));
    }

    @Test
    public void historySourceLabelWaitsForVodConfigAndRefreshesWhenReady() throws Exception {
        String history = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        assertTrue(history.contains("if (getCid() != VodConfig.getCid()) return ResUtil.getString(R.string.history_other_config);"));
        assertTrue(history.contains("if (VodConfig.get().getSites().isEmpty()) return \"\";"));
        assertTrue(history.contains("ResUtil.getString(R.string.history_source_unavailable)"));

        // HistoryActivity 合并成单类后不再有 per-flavour 副本，只需断言一次。
        String activity = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryActivity.java");
        assertTrue("history page must observe VOD config completion", activity.contains("public void onConfigEvent(ConfigEvent event)"));
        // 合并后的单类把守卫与刷新写在同一行（原先两侧是带花括号的块）。语义相同，按行断言。
        assertTrue("history page must refresh labels only after VOD config events",
                activity.contains("if (event.isVod() && mAdapter != null) mAdapter.notifyDataSetChanged();"));

        String defaults = read("app/src/main/res/values/strings.xml");
        String chinese = read("app/src/main/res/values-zh-rCN/strings.xml");
        assertTrue(defaults.contains("<string name=\"history_source_unavailable\">Source unavailable</string>"));
        assertTrue(chinese.contains("<string name=\"history_other_config\">其他配置</string>"));
        assertTrue(chinese.contains("<string name=\"history_source_unavailable\">接口已失效</string>"));
    }
    @Test
    public void resolvedPlaybackPreservesHistoryBackdrop() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            assertTrue(source.contains("intent.putExtra(\"wallPic\", source.getWallPic())"));
        }
    }

    @Test
    public void resolvedHistoryUsesTheSameDetailModeRoutingAsOrdinaryHistory() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            int start = source.indexOf("public static void startFromResolvedHistory");
            int end = source.indexOf("\n    public static", start + 1);
            String method = source.substring(start, end);
            String detailGuard = mode.equals("leanback")
                    ? "shouldOpenLegacyTmdbDetail(target.getSiteKey(), target.getId(), false)"
                    : "shouldOpenLegacyTmdbDetail(target.getSiteKey(), target.getId())";
            int guard = method.indexOf(detailGuard);
            int detailLaunch = method.indexOf("TmdbDetailActivity.startFromResolvedHistory(activity, source, target, flag, episode)");
            int directLaunch = method.indexOf("new Intent(activity, VideoActivity.class)");

            assertTrue(mode + " resolved history must honor the configured detail mode", guard >= 0);
            assertTrue(mode + " resolved history must enter the standard detail route before direct playback", detailLaunch > guard && directLaunch > detailLaunch);
        }
    }

    @Test
    public void manualSearchDoesNotDropResumeContextOnFolderResults() throws Exception {
        String mobile = read("app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/CollectFragmentPhone.java");
        String leanback = read("app/src/main/java/com/fongmi/android/tv/ui/activity/CollectActivity.java");

        // 单包化后 CollectFragmentPhone 经 ActivityLauncher 按类名反射启动 FolderActivity，
        // 断言随之改为「同一组参数仍原样传给 startFolder」，语义不变。
        assertTrue(mobile.contains("ActivityLauncher.startFolder(requireActivity(), item.getSiteKey(), Result.folder(item), getHistoryResumeCid(), getHistoryResumeKey(), getHistoryResumeTargetCid())"));
        assertTrue(leanback.contains("VodActivity.start(this, item.getSiteKey(), Result.folder(item), 0, getHistoryResumeCid(), getHistoryResumeKey(), getHistoryResumeTargetCid())"));
        assertFalse(mobile.contains("Notify.show(R.string.history_source_episode_missing)"));
    }

    @Test
    public void manualSearchCarriesHistoryContextUntilVodSelection() throws Exception {
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/SearchActivity.java", "directFromHistory");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/CollectFragmentPhone.java", "HistoryResumeCoordinator.openSelected");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/SearchActivity.java", "directFromHistory");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/CollectActivity.java", "HistoryResumeCoordinator.openSelected");
    }

    @Test
    public void manualSearchRejectsResultsAfterTheVodConfigChanges() throws Exception {
        String coordinator = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");
        assertTrue(coordinator.contains("int targetCid, Vod selected"));
        assertTrue(coordinator.contains("if (VodConfig.getCid() != targetCid)"));
        assertTrue(coordinator.contains("showSearchFallback(activity, current, targetCid)"));
        assertTrue(coordinator.contains("openSearch(activity, history.getCid(), HistoryResumePayload.encode(history), targetCid, history.getVodName())"));

        for (String path : new String[]{
                "app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/CollectFragmentPhone.java",
                "app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/TypeFragmentPhone.java",
                "app/src/main/java/com/fongmi/android/tv/ui/activity/CollectActivity.java",
                "app/src/main/java/com/fongmi/android/tv/ui/fragment/tv/TypeFragmentTv.java"}) {
            String source = read(path);
            assertTrue(path + " must carry the target cid", source.contains("getHistoryResumeTargetCid()"));
            assertTrue(path + " must pass the target cid to the coordinator", source.contains("getHistoryResumeTargetCid(), item"));
        }
    }

    @Test
    public void automaticResolverSkipsNonPlayableSearchEntries() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");

        assertTrue(source.contains("vod == null || vod.isFolder() || vod.isAction()"));
        assertTrue(source.contains("selected.isFolder() || selected.isAction()"));
    }

    @Test
    public void resolvedDetailFallsBackToTheValidatedCandidateVodId() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");

        assertTrue(source.contains("if (detail.getId().isEmpty()) detail.setId(candidate.getId())"));
    }

    @Test
    public void manualSearchPreservesHistoryContextThroughFolders() throws Exception {
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/FolderActivity.java", "historyResumeCid");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/FolderFragmentPhone.java", "historyResumeKey");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/fragment/phone/TypeFragmentPhone.java", "HistoryResumeCoordinator.openSelected");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/activity/VodActivity.java", "historyResumeCid");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/fragment/tv/FolderFragmentTv.java", "historyResumeKey");
        assertContains("app/src/main/java/com/fongmi/android/tv/ui/fragment/tv/TypeFragmentTv.java", "HistoryResumeCoordinator.openSelected");
    }

    @Test
    public void indexFolderItemsContinueHistoryAwareSearchInsteadOfResolvingAsVod() throws Exception {
        // 4.6-c6 后两侧 TypeFragment 已改名并再包一层 tv/phone 子包，但类体未变；
        // mode 只用来选文件，断言内容两侧一致。
        for (String scoped : new String[]{
                "main/java/com/fongmi/android/tv/ui/fragment/phone/TypeFragmentPhone.java",
                "main/java/com/fongmi/android/tv/ui/fragment/tv/TypeFragmentTv.java"}) {
            String source = read("app/src/" + scoped);
            int method = source.indexOf("public void onItemClick(Vod item)");
            int indexBranch = source.indexOf("getSite().isIndex()", method);
            int selectedBranch = source.indexOf("HistoryResumeCoordinator.openSelected", method);

            assertTrue(indexBranch > method && indexBranch < selectedBranch);
            assertTrue(source.indexOf("HistoryResumeCoordinator.openSearch", indexBranch) > indexBranch);
        }
    }

    @Test
    public void automaticResolverUsesTheConfiguredSearchPool() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");

        assertTrue(source.contains("new ExecutorCompletionService<>(Task.searchPoolExecutor())"));
    }

    @Test
    public void automaticResumeUsesFullSearchAndPersistentLightProgress() throws Exception {
        String resolver = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");
        String coordinator = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");

        assertTrue(resolver.contains("SiteApi.searchContent(site, history.getVodName(), false, \"1\")"));
        assertTrue(coordinator.contains("ProgressBar"));
        assertTrue(coordinator.contains("R.style.Theme_WebHTV_Dialog"));
        assertTrue(coordinator.contains("setCancelable(false)"));
        assertTrue(coordinator.contains("dismiss(loading)"));
        assertFalse(coordinator.contains("Notify.show(R.string.history_source_searching)"));
    }

    @Test
    public void resolvedPlaybackReloadsHistoryBeforeLaunching() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");

        assertTrue(source.contains("History current = HistoryResumePayload.restore"));
        assertTrue(source.contains("VideoActivity.startFromResolvedHistory(activity, current"));
        assertTrue(source.contains("Notify.show(R.string.history_record_missing)"));
    }

    @Test
    public void quarterlyResumeReferenceSurvivesDirectAndSearchLaunches() throws Exception {
        String coordinator = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");
        String detail = read("app/src/main/java/com/fongmi/android/tv/ui/activity/TmdbDetailActivity.java");
        String mobileSearch = read("app/src/main/java/com/fongmi/android/tv/ui/activity/SearchActivity.java");
        String leanbackSearch = read("app/src/main/java/com/fongmi/android/tv/ui/activity/CollectActivity.java");

        assertTrue(coordinator.contains("HistoryResumePayload.restore(sourceCid, sourceKey)"));
        assertTrue(coordinator.contains("HistoryResumePayload.restore(history.getCid(), resumePayload)"));
        assertTrue(detail.contains("HistoryResumePayload.restore("));
        // 单包化把 SearchActivity 的 directFromHistory 改为经 ActivityLauncher 转发到
        // CollectActivity.startFromHistory，payload 的编码点因此只剩一处（CollectActivity）。
        // 断言跟随职责迁移：入口仍在 SearchActivity，编码仍必须发生。
        assertTrue(mobileSearch.contains("startCollectFromHistory"));
        assertTrue(leanbackSearch.contains("HistoryResumePayload.encode(history)"));
        for (String mode : new String[]{"mobile", "leanback"}) {
            String player = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            assertTrue(player.contains("HistoryResumePayload.restore("));
            assertTrue(player.contains("EXTRA_TMDB_PLAY_FLAG_KEY"));
            assertTrue(player.contains("TmdbUIAdapter.selectPlaybackFlag"));
        }
    }

    @Test
    public void asynchronousSourceResolutionNeverCombinesOldEpisodeWithNewProgress() throws Exception {
        String coordinator = read("app/src/main/java/com/fongmi/android/tv/ui/activity/HistoryResumeCoordinator.java");

        assertTrue(coordinator.contains("if (!isSameResumeVersion(history, current))"));
        assertTrue(coordinator.contains("openSelected(activity, sourceCid, sourceKey, targetCid, selected);"));
        assertTrue(coordinator.contains("resolveAuto(activity, current);"));
    }

    @Test
    public void bothPlayersAbortWhenExplicitResumeHistoryDisappears() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");

            assertTrue(source.contains("hasIntentResumeHistory() && resumeHistory == null"));
            assertTrue(source.contains("Notify.show(R.string.history_record_missing)"));
            assertTrue(source.contains("if (!checkHistory(item)) return;"));
        }
    }

    @Test
    public void automaticDetailValidationHonorsTheOverallDeadline() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");

        assertTrue(source.contains("future.get(remaining, TimeUnit.NANOSECONDS)"));
        assertTrue(source.contains("future.cancel(true)"));
    }

    @Test
    public void automaticSearchPreservesCancellationInterrupts() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/history/HistorySourceResolver.java");
        int start = source.indexOf("private static List<Candidate> searchCandidates");
        int end = source.indexOf("private static Resolved resolveCandidateBefore", start);
        String method = source.substring(start, end);

        assertTrue(method.contains("catch (InterruptedException e)"));
        assertTrue(method.contains("Thread.currentThread().interrupt()"));
        assertFalse(source.contains("catch (Throwable"));

        start = source.indexOf("private static List<Candidate> searchSite");
        end = source.indexOf("private static Resolved resolveCandidate", start);
        method = source.substring(start, end);
        assertTrue(method.contains("catch (InterruptedException e)"));
        assertTrue(method.contains("Thread.currentThread().interrupt()"));

        start = source.indexOf("private static Resolved resolveCandidate(");
        end = source.indexOf("private static TmdbItem cachedTmdb", start);
        method = source.substring(start, end);
        assertTrue(method.contains("catch (InterruptedException e)"));
        assertTrue(method.contains("Thread.currentThread().interrupt()"));
    }

    @Test
    public void unstableTmdbMetadataDoesNotFanOutDeletion() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        int start = source.indexOf("private History deleteRelated(boolean global)");
        int end = source.indexOf("private static void notifyChanged()", start);
        String method = source.substring(start, end);

        assertTrue(method.contains("if (!identity.isEmpty() && !identity.startsWith(\"source:\") && Setting.isHistoryAggregationEffective())"));
        assertFalse(method.contains("findByTmdbId(getCid(), getTmdbId())"));
    }

    @Test
    public void seasonAwareDeletionDoesNotFanOutToOtherSeasons() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        int start = source.indexOf("private History deleteRelated(boolean global)");
        int end = source.indexOf("private static void notifyChanged()", start);
        String method = source.substring(start, end);

        assertTrue("season-aware history deletion must retain the exact display identity",
                method.contains("identity.equals(HistoryDisplayPolicy.tmdbIdentity(item))"));
    }

    @Test
    public void playbackAggregationUsesMediaTypeQualifiedTmdbIdentity() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        int start = source.indexOf("private static History findPlaybackByTmdb(");
        int end = source.indexOf("private static", start + 1);
        String method = source.substring(start, end);

        assertTrue(method.contains("findByTmdbIdentity"));
        assertFalse(method.contains("findByTmdbId("));
    }

    @Test
    public void exactKeyPlaybackHistoryUsesCurrentRouteRebinding() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        int start = source.indexOf("private static History findPlayback(String key, List<String> vodNames");
        int end = source.indexOf("private static History findPlaybackByTmdb", start);
        String method = source.substring(start, end);

        assertTrue(method.contains("History own = findPlaybackCandidate(key, Collections.singletonList(history), flags, expectedSeason);"));
        assertFalse(method.contains("if (isSeasonEligible(history, key, expectedSeason)) return history;"));
    }

    @Test
    public void globalClearOnlyDeletesTracksOwnedByHistoryRecords() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        int start = source.indexOf("public static void deleteForDisplay()");
        int end = source.indexOf("public static void sync(", start);
        String method = source.substring(start, end);

        assertTrue(method.contains("getHistoryDao().findAll()"));
        assertTrue(method.contains("PlaybackProgressWriter.deleteAllFromUser(cid)"));
        assertFalse(method.contains("getTrackDao().delete(item.getKey())"));
        assertFalse(method.contains("getTrackDao().deleteAll()"));
    }

    @Test
    public void globalDisplayQueryIsIsolatedFromGenericHistoryGet() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/bean/History.java");
        assertTrue(source.contains("public static List<History> getForDisplay()"));
        assertTrue(source.contains("HistoryDao().findAll()") || source.contains("getHistoryDao().findAll()"));
        assertTrue(source.contains("if (!Setting.isGlobalHistoryEnabled()) return get();"));
    }

    @Test
    public void resolvedPlaybackRebindsHistoryToTargetMetadata() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            int start = source.indexOf("private boolean checkHistory(Vod item)");
            int end = source.indexOf("private void enrichHistoryMeta", start);
            String method = source.substring(start, end);

            assertTrue(method.contains("mHistory.setVodName(historyVodName(item))"));
            assertTrue(method.contains("mHistory.setVodPic(getInitialArtwork(item))"));
            // 推送片名的兜底写在 historyVodName 里，断言必须切到该方法体内：整文件搜索会命中
            // 别处同名字符串（含注释），helper 被删掉或改空也照样通过。
            int helper = source.indexOf("private String historyVodName(Vod item)");
            assertTrue("historyVodName must exist", helper > 0);
            int helperEnd = source.indexOf("private History createHistory(Vod item)", helper);
            assertTrue("historyVodName must be followed by createHistory", helperEnd > helper);
            String body = source.substring(helper, helperEnd);
            assertTrue(body.contains("PushParser.fromId(getId())"));
            assertTrue(body.contains("TmdbMatchPolicy.shouldAutoMatchPushTitle(intentName)"));
        }
    }

    @Test
    public void explicitResumeDoesNotDeleteSourceHistoryInIncognitoMode() throws Exception {
        for (String mode : new String[]{"mobile", "leanback"}) {
            String source = read("app/src/" + mode + "/java/com/fongmi/android/tv/ui/activity/VideoActivity.java");
            assertTrue(source.contains("resumeHistory == null && Setting.isIncognito()"));
        }
    }

    @Test
    public void leanbackSearchStaysUsableWhenSelectedSourceCannotResume() throws Exception {
        String source = read("app/src/main/java/com/fongmi/android/tv/ui/activity/CollectActivity.java");
        int method = source.indexOf("public void onItemClick(Vod item)");
        int resume = source.indexOf("if (!item.isFolder() && isHistoryResume())", method);
        int leaving = source.indexOf("mLeavingForPlayback = true", method);
        assertTrue("history selection must resolve before the search page enters leaving state", resume > method && resume < leaving);
    }

    private static void assertContains(String path, String token) throws Exception {
        assertTrue(path + " must contain " + token, read(path).contains(token));
    }

    /**
     * c6 之后 {@code app/src/{{leanback,mobile}}/...} 已不存在：两套实现搬进了
     * {@code src/main} 并改名为 {@code XxxTv} / {@code XxxPhone}。读取源码的测试
     * 因此需要在这里重定向一次，而不是各自去拼一个已经删除的目录。
     *
     * <p>依次尝试：原路径（含去掉 {@code app/} 前缀的变体）→ 把 flavour 段换成
     * {@code src/main} 的原文件名 → 加 {@code Tv}/{@code Phone} 后缀。全部落空时
     * 抛出带完整候选列表的异常：静默跳过会让断言在错误的前提下"通过"。
     */
    private static Path c6Path(String relative) {
        java.util.List<String> tried = new java.util.ArrayList<>();
        String normalised = relative.replace('\\', '/');
        if (normalised.startsWith("app/")) normalised = normalised.substring(4);
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("src/(leanback|mobile)/(?:main/)?(.*)$")
                .matcher(normalised);
        java.util.List<String> candidates = new java.util.ArrayList<>();
        if (matcher.find()) {
            String side = "leanback".equals(matcher.group(1)) ? "Tv" : "Phone";
            String tail = matcher.group(2);
            candidates.add("src/main/" + tail);
            int dot = tail.lastIndexOf('.');
            if (dot > 0) {
                candidates.add("src/main/" + tail.substring(0, dot) + side + tail.substring(dot));
            }
        } else {
            candidates.add(normalised);
        }
        for (String candidate : candidates) {
            tried.add(candidate);
            Path path = Path.of(candidate);
            if (Files.exists(path)) return path;
        }
        throw new IllegalStateException("no c6 successor for '" + relative + "'; tried " + tried);
    }

    private static String read(String relative) throws Exception {
        Path path = Path.of(relative);
        if (!Files.exists(path) && relative.startsWith("app/")) path = Path.of(relative.substring(4));
        if (!Files.exists(path)) path = c6Path(relative);
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
