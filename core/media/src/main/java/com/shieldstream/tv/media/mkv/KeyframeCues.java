package com.shieldstream.tv.media.mkv;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.SeekMap;
import java.util.ArrayList;
import java.util.List;

/**
 * El índice de un MKV tal cual lo usa el reproductor, y aparte los puntos que son de la pista de vídeo. Los demás son de
 * los subtítulos y ahí no empieza ninguna imagen: para sacar una miniatura no valen.
 */
@UnstableApi
public final class KeyframeCues implements SeekMap {

  /** Un fotograma clave: el clúster en el que está y, si el archivo lo dice, dónde empieza dentro (o -1). */
  public static final class Cue {
    public final long timeUs;
    public final long clusterPosition;
    public final long blockOffset;

    Cue(long timeUs, long clusterPosition, long blockOffset) {
      this.timeUs = timeUs;
      this.clusterPosition = clusterPosition;
      this.blockOffset = blockOffset;
    }
  }

  private final SeekMap delegate;

  /** Por orden de tiempo; vacía si el archivo no distingue pistas. */
  public final List<Cue> video;

  KeyframeCues(SeekMap delegate, List<Cue> video) {
    this.delegate = delegate;
    this.video = video;
  }

  @Override
  public boolean isSeekable() {
    return delegate.isSeekable();
  }

  @Override
  public long getDurationUs() {
    return delegate.getDurationUs();
  }

  @Override
  public SeekPoints getSeekPoints(long timeUs) {
    return delegate.getSeekPoints(timeUs);
  }

  /** Va apuntando lo que dicen los Cues. */
  static final class Builder {
    private static final int UNSET = -1;

    private static final class Entry {
      long timeUs;
      long track;
      long cluster;
      long offset;
    }

    private final List<Entry> entries = new ArrayList<>();
    private long track;
    private long cluster;
    private long offset;

    void startPosition() {
      track = UNSET;
      cluster = UNSET;
      offset = UNSET;
    }

    void track(long value) {
      track = value;
    }

    void cluster(long value) {
      cluster = value;
    }

    void offset(long value) {
      offset = value;
    }

    void endPosition(long timeUs) {
      if (cluster == UNSET || track == UNSET) return;
      Entry entry = new Entry();
      entry.timeUs = timeUs;
      entry.track = track;
      entry.cluster = cluster;
      entry.offset = offset;
      entries.add(entry);
    }

    KeyframeCues build(SeekMap delegate, long videoTrack, long segmentPosition) {
      List<Cue> video = new ArrayList<>();
      long last = Long.MIN_VALUE;
      for (Entry entry : entries) {
        // En orden y sin repetir: si no, no se puede buscar en ellos.
        if (entry.track != videoTrack || entry.timeUs <= last) continue;
        last = entry.timeUs;
        video.add(new Cue(entry.timeUs, segmentPosition + entry.cluster, entry.offset));
      }
      return new KeyframeCues(delegate, video);
    }
  }
}
