package io.github.docweavekit.apibridge.archive;

/** Snapshot of work so far. Totals are unknown until the ledger is committed. */
public final class ExtractProgress {
  public final Phase phase;
  public final long outputBytes, decodedBytes, workingBytes, peakWorkingBytes, downloadBytes;
  public final int entries, files, depth;
  public final String archive, entry;

  ExtractProgress(Operation op) {
    phase = op.phase;
    outputBytes = op.output;
    decodedBytes = op.decoded;
    workingBytes = op.working;
    peakWorkingBytes = op.peak;
    downloadBytes = op.downloaded;
    entries = op.entries;
    files = op.plan.size();
    depth = op.currentDepth;
    archive = op.currentArchive;
    entry = op.currentEntry;
  }
}
