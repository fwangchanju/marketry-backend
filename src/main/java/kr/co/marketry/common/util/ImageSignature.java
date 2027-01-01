package kr.co.marketry.common.util;

/** 파일 앞머리로 JPEG·PNG를 알아본다. 파일 이름이나 브라우저가 보낸 형식은 믿지 않는다. */
public final class ImageSignature {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private ImageSignature() {}

    public static boolean isJpeg(byte[] source) {
        return startsWith(source, JPEG);
    }

    public static boolean isPng(byte[] source) {
        return startsWith(source, PNG);
    }

    private static boolean startsWith(byte[] source, byte[] signature) {
        if (source.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (source[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }
}
