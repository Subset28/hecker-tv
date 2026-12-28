package com.hecking.tvlauncher;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;

final class Net {

    private Net() { }

    /** The whole response, or an error for anything but 200. Always closes the connection. */
    static byte[] body(HttpURLConnection c, int max) throws IOException {
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new FileNotFoundException("HTTP 404");
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                return readAll(in, max);
            }
        } finally {
            c.disconnect();
        }
    }

    static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new IOException("too large");
        }
        return out.toByteArray();
    }
}
