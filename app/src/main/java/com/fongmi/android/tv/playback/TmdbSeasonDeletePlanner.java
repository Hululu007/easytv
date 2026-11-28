package com.fongmi.android.tv.playback;

import android.text.TextUtils;

import com.fongmi.android.tv.bean.HistoryView;
import com.fongmi.android.tv.bean.TmdbSeasonProgress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure planning for a single-season history deletion. */
public final class TmdbSeasonDeletePlanner {

    private TmdbSeasonDeletePlanner() {
    }

    public static Plan plan(List<? extends HistoryView> histories, List<TmdbSeasonProgress> snapshots,
                            int cid, String mediaType, int tmdbId, int seasonNumber) {
        List<String> deleteRoutes = new ArrayList<>();
        Map<String, TmdbSeasonProgress> restoreRoutes = new LinkedHashMap<>();
        String normalizedType = TmdbSeasonProgress.normalizeMediaType(mediaType);
        for (HistoryView history : histories == null ? List.<HistoryView>of() : histories) {
            if (history == null || history.getCid() != cid || history.getTmdbId() != tmdbId
                    || !normalizedType.equals(TmdbSeasonProgress.normalizeMediaType(history.getMediaType()))
                    || history.getTmdbSeasonNumber() != seasonNumber
                    || history.getTmdbEpisodeNumber() <= 0 || TextUtils.isEmpty(history.identity())) continue;
            TmdbSeasonProgress replacement = newestOtherSeason(snapshots, history, cid, normalizedType, tmdbId, seasonNumber);
            if (replacement == null) deleteRoutes.add(history.identity());
            else restoreRoutes.put(history.identity(), replacement);
        }
        return new Plan(Collections.unmodifiableList(deleteRoutes),
                Collections.unmodifiableMap(restoreRoutes));
    }

    private static TmdbSeasonProgress newestOtherSeason(List<TmdbSeasonProgress> snapshots,
                                                        HistoryView history, int cid, String mediaType,
                                                        int tmdbId, int deletedSeason) {
        TmdbSeasonProgress result = null;
        for (TmdbSeasonProgress snapshot : snapshots == null ? List.<TmdbSeasonProgress>of() : snapshots) {
            if (snapshot == null || snapshot.cid != cid || snapshot.tmdbId != tmdbId
                    || !mediaType.equals(TmdbSeasonProgress.normalizeMediaType(snapshot.mediaType))
                    || snapshot.seasonNumber == deletedSeason || snapshot.episodeNumber <= 0
                    || !TextUtils.equals(snapshot.sourceHistoryKey, history.identity())) continue;
            if (result == null || snapshot.updatedAt > result.updatedAt) result = snapshot;
        }
        return result;
    }

    public record Plan(List<String> deleteRouteKeys, Map<String, TmdbSeasonProgress> restoreRoutes) {
    }
}
