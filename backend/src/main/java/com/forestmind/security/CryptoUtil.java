package com.forestmind.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * API Key 加密存储：AES-256-GCM（随机 12 字节 IV + 128 位认证标签）。
 * <p>
 * 根密钥来源（优先级从高到低）：
 * 1. 环境变量 CRYPTO_SECRET；
 * 2. 密钥文件 forestmind.key-file（默认在上传目录的 .keys/crypto.key，Docker 部署时位于数据卷内）——
 *    两者都没有时，首次启动自动生成 32 字节随机密钥写入该文件（权限 600），之后一直复用。
 * 代码和仓库里不再有任何默认密钥；旧版本的公开默认值只用于把旧密文解开后重新加密（见 {@link #reencryptIfLegacy}）。
 */
@Slf4j
@Component
public class CryptoUtil {
    /** 旧版本写在配置里的公开默认值，仅用于迁移，不再用于加密 */
    private static final String LEGACY_DEFAULT = "forestmind-apikey-crypto-secret-change-me";
    private static final SecureRandom RND = new SecureRandom();
    private final SecretKeySpec key;
    private final SecretKeySpec legacyKey;
    private final String source;

    public CryptoUtil(@Value("${forestmind.crypto-secret:}") String secret,
                      @Value("${forestmind.key-file:${forestmind.upload-dir}/.keys/crypto.key}") String keyFile) throws Exception {
        String s = secret == null ? "" : secret.trim();
        if (s.isEmpty() || LEGACY_DEFAULT.equals(s)) {
            if (LEGACY_DEFAULT.equals(s)) log.warn("CRYPTO_SECRET 仍是旧版公开默认值，已忽略，改用本地密钥文件");
            s = loadOrCreate(Path.of(keyFile).toAbsolutePath());
            source = "密钥文件 " + Path.of(keyFile).toAbsolutePath();
        } else {
            source = "环境变量 CRYPTO_SECRET";
        }
        this.key = derive(s);
        this.legacyKey = derive(LEGACY_DEFAULT);
        log.info("API Key 根密钥来自：{}", source);
    }

    /** 读取密钥文件，不存在时生成 32 字节随机密钥（JWT 签名密钥也复用这个方法） */
    public static String loadOrCreate(Path file) throws Exception {
        if (Files.exists(file)) {
            String v = Files.readString(file, StandardCharsets.UTF_8).trim();
            if (!v.isEmpty()) return v;
        }
        Files.createDirectories(file.getParent());
        byte[] b = new byte[32];
        RND.nextBytes(b);
        String v = Base64.getEncoder().encodeToString(b);
        Files.writeString(file, v, StandardCharsets.UTF_8);
        try { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------")); } catch (Exception ignored) { /* Windows */ }
        log.info("首次启动：已生成随机密钥文件 {}（随数据卷一起备份）", file);
        return v;
    }

    private static SecretKeySpec derive(String secret) throws Exception {
        return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)), "AES");
    }

    public String source() { return source; }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            RND.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + enc.length).put(iv).put(enc).array());
        } catch (Exception e) {
            throw new IllegalStateException("加密失败", e);
        }
    }

    public String decrypt(String cipherText) {
        try {
            return decrypt(cipherText, key);
        } catch (Exception e) {
            throw new IllegalStateException("解密失败，可能是根密钥被更换", e);
        }
    }

    private static String decrypt(String cipherText, SecretKeySpec k) throws Exception {
        byte[] all = Base64.getDecoder().decode(cipherText);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, all, 0, 12));
        return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    }

    /**
     * 迁移：密文能用当前密钥解开则返回 null（无需处理）；
     * 只能用旧版公开默认值解开时，解密后用当前密钥重新加密并返回新密文；两者都解不开则抛异常。
     */
    public String reencryptIfLegacy(String cipherText) {
        try { decrypt(cipherText, key); return null; } catch (Exception ignored) { }
        try { return encrypt(decrypt(cipherText, legacyKey)); }
        catch (Exception e) { throw new IllegalStateException("无法解密（根密钥与加密时不一致）"); }
    }

    /** 脱敏显示：sk-a****wxyz */
    public static String mask(String key) {
        if (key == null || key.isBlank()) return "";
        if (key.length() <= 8) return "****";
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }
}
