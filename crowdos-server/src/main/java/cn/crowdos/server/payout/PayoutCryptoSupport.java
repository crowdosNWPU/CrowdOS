/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.server.payout;

import cn.crowdos.server.service.RuntimeStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Pure-JDK AES-256-GCM encryption and account-masking utility for worker payout profiles.
 *
 * <p>Key resolution order:
 * <ol>
 *   <li>Explicit property {@code crowdos.payout.encryption-key};</li>
 *   <li>Environment variable {@code CROWDOS_PAYOUT_ENCRYPTION_KEY};</li>
 *   <li>Auto-generated 256-bit key persisted in {@code ${crowdos.storage-dir}/.payout-master.key}
 *       (kept outside git inside runtime storage so encrypted H2 rows survive server restarts);</li>
 *   <li>Ephemeral in-memory 256-bit key when running in pure {@code MEMORY} mode.</li>
 * </ol>
 * Plaintext account numbers and key material are NEVER written to logs.</p>
 */
@Component
public class PayoutCryptoSupport {

    public static final String ENV_ENCRYPTION_KEY = "CROWDOS_PAYOUT_ENCRYPTION_KEY";
    public static final String KEY_FILE_NAME = ".payout-master.key";

    private static final Logger LOGGER = LoggerFactory.getLogger(PayoutCryptoSupport.class);
    private static final String CIPHER_ALGO = "AES/GCM/NoPadding";
    private static final String CIPHERTEXT_PREFIX = "v1:";
    private static final int AES_KEY_BYTES = 32;
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final PayoutProperties payoutProperties;
    private final Path storageDir;
    private final SecureRandom secureRandom = new SecureRandom();
    private volatile SecretKey cachedKey;

    @Autowired
    public PayoutCryptoSupport(
            ObjectProvider<PayoutProperties> payoutPropertiesProvider,
            ObjectProvider<RuntimeStateStore> stateStoreProvider) {
        this(
                payoutPropertiesProvider == null ? null : payoutPropertiesProvider.getIfAvailable(),
                resolveStorageDir(stateStoreProvider == null ? null : stateStoreProvider.getIfAvailable())
        );
    }

    public PayoutCryptoSupport(PayoutProperties payoutProperties, Path storageDir) {
        this.payoutProperties = payoutProperties != null ? payoutProperties : new PayoutProperties();
        this.storageDir = storageDir == null ? null : storageDir.toAbsolutePath().normalize();
    }

    private static Path resolveStorageDir(RuntimeStateStore stateStore) {
        return stateStore == null ? null : stateStore.getStorageDir();
    }

    /**
     * Encrypts a sensitive payout account string using AES-256-GCM with a fresh 96-bit IV.
     *
     * @param plaintext raw account number (e.g. phone/email/bank card)
     * @return versioned ciphertext {@code v1:<base64(iv || ciphertext+tag)>}, or {@code null} if blank
     */
    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.trim().isEmpty()) {
            return null;
        }
        String clean = plaintext.trim();
        byte[] iv = new byte[GCM_IV_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(CIPHER_ALGO);
            cipher.init(Cipher.ENCRYPT_MODE, resolveSecretKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(clean.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return CIPHERTEXT_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt payout account material", ex);
        }
    }

    /**
     * Decrypts a versioned AES-256-GCM ciphertext produced by {@link #encrypt(String)}.
     *
     * @param ciphertext versioned ciphertext string
     * @return decrypted plaintext account string, or {@code null} if input is blank
     */
    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.trim().isEmpty()) {
            return null;
        }
        String trimmed = ciphertext.trim();
        if (!trimmed.startsWith(CIPHERTEXT_PREFIX)) {
            throw new IllegalArgumentException("Unsupported payout ciphertext envelope version");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(trimmed.substring(CIPHERTEXT_PREFIX.length()));
            if (combined.length <= GCM_IV_BYTES) {
                throw new IllegalArgumentException("Truncated payout ciphertext payload");
            }
            byte[] iv = new byte[GCM_IV_BYTES];
            byte[] encrypted = new byte[combined.length - GCM_IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_BYTES);
            System.arraycopy(combined, GCM_IV_BYTES, encrypted, 0, encrypted.length);

            Cipher cipher = Cipher.getInstance(CIPHER_ALGO);
            cipher.init(Cipher.DECRYPT_MODE, resolveSecretKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(encrypted);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Failed to decrypt payout account material", ex);
        }
    }

    /**
     * Masks a raw payout account for safe display in APIs, UI, and audit summaries
     * (e.g. {@code 13812345678 -> 138****5678}, {@code alice@nwpu.edu.cn -> al****@nwpu.edu.cn}).
     */
    public static String maskAccount(String rawAccount) {
        if (rawAccount == null) {
            return "";
        }
        String trimmed = rawAccount.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        int atIdx = trimmed.indexOf('@');
        if (atIdx > 0 && atIdx < trimmed.length() - 1) {
            String local = trimmed.substring(0, atIdx);
            String domain = trimmed.substring(atIdx);
            int prefixLen = local.length() <= 2 ? 1 : 2;
            return local.substring(0, prefixLen) + "****" + domain;
        }
        int len = trimmed.length();
        if (len >= 8) {
            return trimmed.substring(0, 3) + "****" + trimmed.substring(len - 4);
        }
        if (len >= 5) {
            return trimmed.substring(0, 2) + "****" + trimmed.substring(len - 2);
        }
        if (len >= 2) {
            return trimmed.substring(0, 1) + "****";
        }
        return "****";
    }

    private SecretKey resolveSecretKey() {
        SecretKey existing = cachedKey;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (cachedKey != null) {
                return cachedKey;
            }
            String configured = payoutProperties.getEncryptionKey();
            if (configured == null || configured.trim().isEmpty()) {
                configured = System.getenv(ENV_ENCRYPTION_KEY);
            }
            byte[] keyBytes;
            if (configured != null && !configured.trim().isEmpty()) {
                keyBytes = deriveKeyBytes(configured.trim());
            } else if (storageDir != null) {
                keyBytes = loadOrCreateStorageKey(storageDir);
            } else {
                keyBytes = new byte[AES_KEY_BYTES];
                secureRandom.nextBytes(keyBytes);
            }
            cachedKey = new SecretKeySpec(keyBytes, "AES");
            return cachedKey;
        }
    }

    private byte[] deriveKeyBytes(String rawKey) {
        try {
            byte[] decoded = Base64.getDecoder().decode(rawKey);
            if (decoded.length == AES_KEY_BYTES) {
                return decoded;
            }
        } catch (IllegalArgumentException ignored) {
            // Treat as passphrase and hash with SHA-256 below
        }
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return sha256.digest(rawKey.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable in JDK runtime", ex);
        }
    }

    private byte[] loadOrCreateStorageKey(Path dir) {
        Path keyFile = dir.resolve(KEY_FILE_NAME).normalize();
        if (Files.isRegularFile(keyFile)) {
            try {
                String content = new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
                if (!content.isEmpty()) {
                    return deriveKeyBytes(content);
                }
            } catch (IOException ex) {
                LOGGER.warn("Failed reading payout key file; regenerating ephemeral key");
            }
        }
        byte[] fresh = new byte[AES_KEY_BYTES];
        secureRandom.nextBytes(fresh);
        String encoded = Base64.getEncoder().encodeToString(fresh);
        Path tmp = null;
        try {
            if (!Files.exists(dir)) {
                Files.createDirectories(dir);
            }
            tmp = Files.createTempFile(dir, ".payout-key-", ".tmp");
            Files.write(tmp, encoded.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, keyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException fallback) {
                Files.move(tmp, keyFile, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
            LOGGER.info("Initialized local AES-256-GCM payout encryption key file under runtime storage directory");
        } catch (IOException ex) {
            LOGGER.warn("Unable to persist generated payout key file under runtime storage");
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // Best effort cleanup
                }
            }
        }
        return fresh;
    }
}
