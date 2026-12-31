package com.ncm2audio;

/** 从图片字节里读宽高，用于填 FLAC PICTURE 块。读不出来就返回 0。 */
final class ImageInfo {

    private ImageInfo() {
    }

    /** @return {width, height} */
    static int[] size(byte[] b) {
        if (b == null || b.length < 24) {
            return new int[]{0, 0};
        }
        // PNG
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return new int[]{be32(b, 16), be32(b, 20)};
        }
        // JPEG
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) {
            int p = 2;
            while (p + 9 < b.length) {
                if ((b[p] & 0xFF) != 0xFF) {
                    p++;
                    continue;
                }
                int marker = b[p + 1] & 0xFF;
                if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                    p += 2;
                    continue;
                }
                int segLen = be16(b, p + 2);
                if (segLen < 2) {
                    break;
                }
                boolean sof = marker >= 0xC0 && marker <= 0xCF
                        && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
                if (sof) {
                    return new int[]{be16(b, p + 7), be16(b, p + 5)};
                }
                p += 2 + segLen;
            }
            return new int[]{0, 0};
        }
        // GIF
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
            return new int[]{le16(b, 6), le16(b, 8)};
        }
        return new int[]{0, 0};
    }

    private static int be16(byte[] b, int o) {
        return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF);
    }

    private static int be32(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static int le16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }
}
