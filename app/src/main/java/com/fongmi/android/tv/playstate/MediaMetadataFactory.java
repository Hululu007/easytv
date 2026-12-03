package com.fongmi.android.tv.playstate;

import android.net.Uri;
import android.text.TextUtils;

import androidx.media3.common.MediaMetadata;

/** {@code MediaMetadata} 的构造（原 {@code PlayerManager.buildMetadata}，ADR-0060）。 */
public final class MediaMetadataFactory {

    private MediaMetadataFactory() {
    }

    public static MediaMetadata build(String title, String artist, String artUri) {
        Uri artwork = TextUtils.isEmpty(artUri) ? null : Uri.parse(artUri);
        return new MediaMetadata.Builder().setTitle(title).setArtist(artist).setArtworkUri(artwork).build();
    }
}
