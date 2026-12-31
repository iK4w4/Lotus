package io.github.ik4w4.lotus.core.config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * Backup-before-write for config migration. Every Lotus code path
 * that rewrites an existing config/messages file during a migration
 * (schema stamp, missing-key merge, split-out-of-LotusShop inherit)
 * copies the file aside FIRST and aborts the write when the backup
 * cannot be made, so a bad migration can never destroy the only
 * copy of an owner's edits.
 *
 * Backup name: {@code <file>.bak-<yyyyMMdd-HHmmss>} next to the
 * original, with a numeric suffix when that name is taken. An
 * existing backup is never overwritten. Backups are plain copies
 * the owner can rename back; Lotus never reads or deletes them.
 *
 * Also the one atomic writer for line-edited configs: preset,
 * difficulty and /lotus config writes go through
 * {@link #writeLinesAtomically} so a crash or full disk mid-write
 * can never leave a truncated config.yml behind.
 *
 * Java 8, no Bukkit types: unit-tested directly.
 */
public final class ConfigBackup {
    private ConfigBackup() {}

    /**
     * Copy {@code file} to a fresh timestamped backup beside it.
     * Returns the backup file, or null when there is nothing to back
     * up (file absent - a first-install write needs no backup).
     * Throws when the file exists but the backup could not be made
     * or verified; the caller must then skip its write.
     */
    public static File backupBeforeWrite(File file, Logger logger)
            throws IOException {
        if (file == null || !file.isFile()) {
            return null;
        }
        File parent = file.getAbsoluteFile().getParentFile();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss",
                Locale.ROOT).format(new Date());
        String base = file.getName() + ".bak-" + stamp;
        File backup = new File(parent, base);
        int suffix = 1;
        while (backup.exists()) {
            backup = new File(parent, base + "-" + suffix);
            suffix++;
        }
        // No REPLACE_EXISTING: if another writer grabbed the name in
        // the meantime this throws instead of clobbering a backup.
        Files.copy(file.toPath(), backup.toPath());
        if (backup.length() != file.length()) {
            throw new IOException("backup of " + file.getName()
                    + " is " + backup.length() + " bytes, original is "
                    + file.length() + "; refusing to write");
        }
        if (logger != null) {
            logger.info("Backed up " + file.getName() + " to "
                    + backup.getName() + " before migration write.");
        }
        return backup;
    }

    /**
     * Replace {@code file} with {@code lines} (UTF-8, LF endings,
     * final newline) atomically: back the current file up first
     * (aborting when the backup fails), write the new content to a
     * temp file in the same directory, flush it to disk, then rename
     * it over the original (ATOMIC_MOVE, plain replace as fallback
     * on filesystems without it). The original stays byte-identical
     * until the rename, and no temp file is left behind on failure.
     */
    public static void writeLinesAtomically(File file, List<String> lines,
                                            Logger logger)
            throws IOException {
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            text.append(line).append('\n');
        }
        writeTextAtomically(file, text.toString(), logger);
    }

    /** writeLinesAtomically for already-joined text. */
    public static void writeTextAtomically(File file, String text,
                                           Logger logger)
            throws IOException {
        writeTextAtomically(file, text, logger, true);
    }

    /** As above; backupFirst=false when the caller already backed up. */
    public static void writeTextAtomically(File file, String text,
                                           Logger logger,
                                           boolean backupFirst)
            throws IOException {
        if (file == null) {
            throw new IOException("no file to write");
        }
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("could not create " + parent);
        }
        if (backupFirst) {
            backupBeforeWrite(file, logger);
        }
        File temp = File.createTempFile(file.getName() + ".", ".tmp",
                parent);
        boolean moved = false;
        try {
            FileOutputStream out = new FileOutputStream(temp);
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
            try {
                Files.move(temp.toPath(), file.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp.toPath(), file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved && temp.exists()) {
                temp.delete();
            }
        }
    }
}
