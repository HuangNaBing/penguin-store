package io.gitee.jesse205.store;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * 增量补丁应用器。纯 Java，无 native、无第三方依赖。
 *
 * 补丁格式 PGDL/1（大端）：
 *   头 5 字节 "PGDL" + 0x01
 *   记录：
 *     0x01 COPY   long off, int len          从旧包 offset 处拷 len 字节
 *     0x02 DATA   int len, byte[len]         原文
 *     0x03 DEFLATE int len, byte[len]        raw deflate 压缩块
 */
public final class Delta {

    private static final byte[] MAGIC = {'P', 'G', 'D', 'L', 1};

    public interface Progress {
        void onProgress(long done, long total);
    }

    private Delta() {
    }

    public static boolean isPatch(File f) {
        if (f == null || !f.isFile() || f.length() < MAGIC.length) return false;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[MAGIC.length];
            int n = in.read(b);
            if (n != MAGIC.length) return false;
            for (int i = 0; i < MAGIC.length; i++) if (b[i] != MAGIC[i]) return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 用旧包 + 补丁生成新包。
     *
     * @return 生成的字节数；失败抛异常
     */
    public static long apply(File oldApk, File patch, File out, Progress cb) throws IOException {
        if (!oldApk.isFile()) throw new IOException("旧包不存在");
        long total = patch.length();
        long done = 0;
        long written = 0;

        try (RandomAccessFile src = new RandomAccessFile(oldApk, "r");
             DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(patch), 64 * 1024));
             OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 64 * 1024)) {

            byte[] magic = new byte[MAGIC.length];
            in.readFully(magic);
            for (int i = 0; i < MAGIC.length; i++) {
                if (magic[i] != MAGIC[i]) throw new IOException("补丁格式不符");
            }
            done += MAGIC.length;

            byte[] copyBuf = new byte[256 * 1024];
            int tag;
            while ((tag = in.read()) != -1) {
                done += 1;
                if (tag == 1) {
                    long off = in.readLong();
                    int len = in.readInt();
                    done += 12;
                    src.seek(off);
                    int left = len;
                    while (left > 0) {
                        int n = src.read(copyBuf, 0, Math.min(copyBuf.length, left));
                        if (n <= 0) throw new IOException("旧包读取越界");
                        os.write(copyBuf, 0, n);
                        left -= n;
                        written += n;
                    }
                } else if (tag == 2) {
                    int len = in.readInt();
                    done += 4;
                    int left = len;
                    while (left > 0) {
                        int n = in.read(copyBuf, 0, Math.min(copyBuf.length, left));
                        if (n <= 0) throw new IOException("补丁截断");
                        os.write(copyBuf, 0, n);
                        left -= n;
                        written += n;
                    }
                    done += len;
                } else if (tag == 3) {
                    int len = in.readInt();
                    done += 4;
                    byte[] comp = new byte[len];
                    in.readFully(comp);
                    done += len;
                    Inflater inf = new Inflater(true);
                    try {
                        inf.setInput(comp);
                        while (!inf.finished()) {
                            int n = inf.inflate(copyBuf);
                            if (n == 0) {
                                if (inf.needsInput() || inf.needsDictionary()) break;
                            } else {
                                os.write(copyBuf, 0, n);
                                written += n;
                            }
                        }
                    } catch (DataFormatException e) {
                        throw new IOException("补丁解压失败");
                    } finally {
                        inf.end();
                    }
                } else {
                    throw new IOException("未知记录 " + tag);
                }
                if (cb != null) cb.onProgress(done, total);
            }
        } catch (IOException e) {
            out.delete();
            throw e;
        }
        return written;
    }
}