package app.vercel.hopanywhere;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.*;
import java.net.*;
import java.util.*;

public class OfflineActivity extends Activity {
    private final List<Uri> uris = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final List<Long> sizes = new ArrayList<>();
    private final String token = Long.toHexString(new java.security.SecureRandom().nextLong());
    private ServerSocket server;
    private ImageView qr;
    private TextView info;
    private int address = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 48, 48, 48);
        root.setFitsSystemWindows(true);
        info = new TextView(this);
        info.setGravity(Gravity.CENTER);
        info.setTextSize(16);
        qr = new ImageView(this);
        qr.setOnClickListener(v -> { address++; show(); });
        Button pick = new Button(this);
        pick.setText("Choose files");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, 1);
        });
        root.addView(info);
        root.addView(qr, new LinearLayout.LayoutParams(720, 720));
        root.addView(pick);
        setContentView(root);
        info.setText("Turn on your hotspot (or join the same Wi-Fi), then choose files.");
        try {
            server = new ServerSocket(0);
            new Thread(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket s = server.accept();
                        new Thread(() -> serve(s)).start();
                    } catch (IOException ignored) { }
                }
            }).start();
        } catch (IOException e) {
            info.setText("Could not start offline sharing.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        List<Uri> picked = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) picked.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) picked.add(data.getData());
        synchronized (uris) {
            uris.clear(); names.clear(); sizes.clear();
            for (Uri u : picked) {
                String name = "file";
                long size = -1;
                try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        int z = c.getColumnIndex(OpenableColumns.SIZE);
                        if (n >= 0) name = c.getString(n);
                        if (z >= 0 && !c.isNull(z)) size = c.getLong(z);
                    }
                }
                uris.add(u); names.add(name); sizes.add(size);
            }
        }
        show();
    }

    private void show() {
        if (uris.isEmpty() || server == null) return;
        List<String> ips = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.getName().startsWith("rmnet") || n.getName().startsWith("tun")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) ips.add(a.getHostAddress());
            }
            if (ips.isEmpty()) {
                qr.setImageDrawable(null);
                info.setText("No network found. Turn on your hotspot, then choose files again.");
                return;
            }
            String url = "http://" + ips.get(address % ips.size()) + ":" + server.getLocalPort() + "/" + token + "/";
            BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 360, 360);
            Bitmap bmp = Bitmap.createBitmap(360, 360, Bitmap.Config.RGB_565);
            for (int x = 0; x < 360; x++)
                for (int y = 0; y < 360; y++) bmp.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            qr.setImageBitmap(bmp);
            info.setText(uris.size() + " file(s) ready. Join my network, then scan:\n" + url
                + (ips.size() > 1 ? "\nPage not opening? Tap the code to try another." : "")
                + "\nKeep this screen open.");
        } catch (Exception e) {
            info.setText("Could not create the code.");
        }
    }

    private void serve(Socket s) {
        try (Socket socket = s; OutputStream out = socket.getOutputStream()) {
            socket.setSoTimeout(15000);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
            String line = in.readLine();
            if (line == null) return;
            String[] req = line.split(" ");
            String h;
            while ((h = in.readLine()) != null && !h.isEmpty()) { }
            String prefix = "/" + token + "/";
            if (req.length < 2 || !req[1].startsWith(prefix)) {
                head(out, "404 Not Found", "text/plain", 0, "");
                return;
            }
            String rest = req[1].substring(prefix.length());
            Uri uri = null;
            String name = null;
            long size = -1;
            StringBuilder page = new StringBuilder("<meta charset=utf-8><meta name=viewport content='width=device-width'><h1>Hopanywhere</h1>");
            synchronized (uris) {
                if (rest.isEmpty()) {
                    for (int i = 0; i < names.size(); i++)
                        page.append("<p><a href='").append(i).append("'>")
                            .append(names.get(i).replace("&", "&amp;").replace("<", "&lt;")).append("</a></p>");
                } else {
                    int i = Integer.parseInt(rest);
                    uri = uris.get(i); name = names.get(i); size = sizes.get(i);
                }
            }
            if (uri == null) {
                byte[] body = page.toString().getBytes("UTF-8");
                head(out, "200 OK", "text/html; charset=utf-8", body.length, "");
                out.write(body);
                return;
            }
            try (InputStream file = getContentResolver().openInputStream(uri)) {
                head(out, "200 OK", "application/octet-stream", size,
                    "Content-Disposition: attachment; filename*=UTF-8''" + URLEncoder.encode(name, "UTF-8").replace("+", "%20") + "\r\n");
                byte[] buf = new byte[65536];
                int n;
                while ((n = file.read(buf)) > 0) out.write(buf, 0, n);
            }
        } catch (Exception ignored) { }
    }

    private void head(OutputStream out, String status, String type, long length, String extra) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\n"
            + (length >= 0 ? "Content-Length: " + length + "\r\n" : "")
            + extra + "Connection: close\r\n\r\n").getBytes("UTF-8"));
    }

    @Override
    protected void onDestroy() {
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }
}
