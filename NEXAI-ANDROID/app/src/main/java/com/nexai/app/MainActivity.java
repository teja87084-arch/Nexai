package com.nexai.app;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.view.ViewGroup;
import android.widget.Toast;

import java.io.InputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQUEST_MODEL = 1001;

    private WebView webView;
    private NexaiBridge bridge;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient());

        bridge = new NexaiBridge(this, webView);
        webView.addJavascriptInterface(bridge, "NexaiAndroid");

        webView.loadUrl("file:///android_asset/index.html");
        setContentView(webView);
    }

    public void openModelPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQUEST_MODEL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_MODEL && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;

            webView.evaluateJavascript(
                "window.onModelLoading && window.onModelLoading()", null
            );

            executor.execute(() -> {
                File destination = new File(getFilesDir(), "model.gguf");

                try (
                    InputStream input = getContentResolver().openInputStream(uri);
                    FileOutputStream output = new FileOutputStream(destination)
                ) {
                    if (input == null) throw new Exception("Cannot open selected file");

                    byte[] buffer = new byte[1024 * 1024];
                    int length;

                    while ((length = input.read(buffer)) != -1) {
                        output.write(buffer, 0, length);
                    }

                    output.flush();

                    runOnUiThread(() -> {
                        Toast.makeText(this, "Model copied. Loading...", Toast.LENGTH_SHORT).show();
                        bridge.loadModel(destination.getAbsolutePath());
                    });

                } catch (Exception e) {
                    runOnUiThread(() -> {
                        String error = e.getMessage() == null ? "Model copy failed" : e.getMessage();
                        webView.evaluateJavascript(
                            "window.onNativeError && window.onNativeError(" +
                            org.json.JSONObject.quote(error) + ", 0)", null
                        );
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                    });
                }
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.close();
        executor.shutdown();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
