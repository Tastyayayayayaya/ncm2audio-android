package com.ncm2audio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 单页界面：选文件 / 选文件夹（可含子目录）/ Root 扫描私有目录 → 选输出目录 → 转换。
 * 普通模式不申请任何存储权限，全程走系统文件选择器（SAF）。
 * Root 模式通过 su 读取其他应用私有目录，授权由手机的 root 管理器弹窗确认。
 *
 * 注意：本文件刻意不使用任何匿名内部类。build-tools 34 的 d8 在处理
 * 「匿名类」时会因 InnerClasses 属性缺少外部类名而抛 NullPointerException，
 * 这里全部改用命名的静态嵌套类来规避。
 */
public class MainActivity extends Activity {

    private static final int REQ_FILES = 1001;
    private static final int REQ_DIR = 1002;
    private static final int REQ_SRC_TREE = 1003;

    private static final String PREFS = "ncm2audio";
    private static final String KEY_OUT_URI = "out_tree_uri";
    private static final String KEY_ROOT_PATH = "root_src_path";

    final List<SourceItem> sources = new ArrayList<SourceItem>();
    final Handler ui = new Handler(Looper.getMainLooper());

    Uri treeUri;
    Uri parentDocUri;          // createDocument 需要文档 URI，不能直接用 tree URI
    String treeName = "";
    SharedPreferences prefs;
    final Set<String> existing = new HashSet<String>();
    final Map<String, Uri> existingUris = new HashMap<String, Uri>();
    AlertDialog partialDialog;

    TextView filesLabel;
    TextView dirLabel;
    TextView status;
    ProgressBar progress;
    TextView logView;
    Button startBtn;
    CheckBox coverBox;
    CheckBox tagBox;
    CheckBox subdirBox;
    CheckBox rootBox;
    LinearLayout rootRow;
    EditText rootPathEdit;

    // 源目录扫描状态
    Uri srcTreeUri;
    String srcTreeName = "";
    String sourceKind = "";        // "files" / "saf" / "root"
    String rootDirScanned = "";
    volatile int scanToken;
    volatile boolean scanning;

    volatile boolean stopFlag;
    volatile boolean running;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("NCM 转换器");
        setContentView(buildUi());
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        log("把网易云的 .ncm 转成可直接播放的 flac / mp3，音频不会重新编码。");
        log("用法：选文件，或选文件夹一键批量（可含子目录）；勾 Root 可扫描其他应用私有目录。再选输出目录后点开始。");
        String savedRoot = prefs.getString(KEY_ROOT_PATH, "");
        if (savedRoot != null && !savedRoot.isEmpty()) {
            rootPathEdit.setText(savedRoot);
        }
        restoreOutDir();
    }

    @Override
    protected void onDestroy() {
        if (partialDialog != null) {
            try {
                partialDialog.dismiss();
            } catch (Exception ignored) {
            }
            partialDialog = null;
        }
        super.onDestroy();
    }

    private View buildUi() {
        int pad = dp(16);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        filesLabel = text("未选择文件", 14, Color.DKGRAY);
        root.addView(filesLabel, matchWrap());

        // 第一行：单个/多个文件，或整个文件夹批量
        LinearLayout pickRow = new LinearLayout(this);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);

        Button pickFiles = new Button(this);
        pickFiles.setText("选择 .ncm 文件");
        pickFiles.setAllCaps(false);
        pickFiles.setOnClickListener(new ClickPickFiles(this));
        pickRow.addView(pickFiles, weightWrap(1f));

        Button pickFolder = new Button(this);
        pickFolder.setText("选择文件夹");
        pickFolder.setAllCaps(false);
        pickFolder.setOnClickListener(new ClickPickFolder(this));
        pickRow.addView(pickFolder, weightWrap(1f));

        root.addView(pickRow, matchWrap());

        subdirBox = new CheckBox(this);
        subdirBox.setText("文件夹包含子目录");
        subdirBox.setChecked(true);
        subdirBox.setOnCheckedChangeListener(new ToggleSubdir(this));
        root.addView(subdirBox, matchWrap());

        rootBox = new CheckBox(this);
        rootBox.setText("Root 模式（扫描其他应用私有目录）");
        rootBox.setOnCheckedChangeListener(new ToggleRoot(this));
        root.addView(rootBox, matchWrap());

        rootRow = new LinearLayout(this);
        rootRow.setOrientation(LinearLayout.HORIZONTAL);
        rootRow.setVisibility(View.GONE);

        rootPathEdit = new EditText(this);
        rootPathEdit.setHint("/data/data/包名/files");
        rootPathEdit.setSingleLine(true);
        rootPathEdit.setTextSize(14f);
        rootRow.addView(rootPathEdit, weightWrap(1f));

        Button scanRoot = new Button(this);
        scanRoot.setText("扫描");
        scanRoot.setAllCaps(false);
        scanRoot.setOnClickListener(new ClickScanRoot(this));
        rootRow.addView(scanRoot, wrapWrap());

        root.addView(rootRow, matchWrap());

        dirLabel = text("未选择输出目录", 14, Color.DKGRAY);
        root.addView(dirLabel, matchWrap());

        Button pickDir = new Button(this);
        pickDir.setText("选择输出目录");
        pickDir.setAllCaps(false);
        pickDir.setOnClickListener(new ClickPickDir(this));
        root.addView(pickDir, matchWrap());

        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.HORIZONTAL);
        coverBox = new CheckBox(this);
        coverBox.setText("嵌入封面");
        coverBox.setChecked(true);
        tagBox = new CheckBox(this);
        tagBox.setText("写入标签");
        tagBox.setChecked(true);
        opts.addView(coverBox);
        opts.addView(tagBox);
        root.addView(opts, matchWrap());

        startBtn = new Button(this);
        startBtn.setText("开始转换");
        startBtn.setAllCaps(false);
        startBtn.setOnClickListener(new ClickStart(this));
        root.addView(startBtn, matchWrap());

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        root.addView(progress, matchWrap());

        status = text("就绪", 14, Color.DKGRAY);
        root.addView(status, matchWrap());

        logView = new TextView(this);
        logView.setTextSize(12);
        logView.setTextColor(Color.DKGRAY);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = dp(8);
        root.addView(scroll, lp);

        return root;
    }

    // ── 动作 ──
    void doPickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_FILES);
    }

    void doPickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        startActivityForResult(i, REQ_SRC_TREE);
    }

    void doPickDir() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        startActivityForResult(i, REQ_DIR);
    }

    void doScanRoot() {
        if (running) {
            toast("正在转换，请稍候");
            return;
        }
        String path = rootPathEdit.getText().toString().trim();
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty()) {
            toast("请填写要扫描的目录（绝对路径）");
            return;
        }
        if (!path.startsWith("/")) {
            toast("请填写绝对路径，例如 /data/data/包名/files");
            return;
        }
        prefs.edit().putString(KEY_ROOT_PATH, path).apply();
        startRootScan(path);
    }

    void doStart() {
        if (running) {
            stopFlag = true;
            status.setText("正在停止…");
        } else {
            startConvert();
        }
    }

    // ── 选择器回调 ──
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQ_FILES) {
            ArrayList<SourceItem> items = new ArrayList<SourceItem>();
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                for (int i = 0; i < n; i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    String name = displayName(u);
                    items.add(SourceItem.fromSaf(u, name, name, sizeOf(u)));
                }
            } else if (data.getData() != null) {
                Uri u = data.getData();
                String name = displayName(u);
                items.add(SourceItem.fromSaf(u, name, name, sizeOf(u)));
            }
            scanToken++;
            scanning = false;
            sources.clear();
            sources.addAll(items);
            sourceKind = "files";
            srcTreeUri = null;
            srcTreeName = "";
            rootDirScanned = "";
            filesLabel.setText(sources.isEmpty() ? "未选择文件" : ("已选 " + sources.size() + " 个文件"));
            log("已选择 " + sources.size() + " 个文件");
        } else if (requestCode == REQ_DIR) {
            adoptOutDir(data.getData(), true, true);
        } else if (requestCode == REQ_SRC_TREE) {
            Uri t = data.getData();
            if (t != null) {
                String where = friendlyTreeName(t);
                startSafScan(t, where);
            }
        }
    }

    // ── 扫描源目录 ──

    void startSafScan(Uri tree, String where) {
        if (running) {
            toast("正在转换，请稍候");
            return;
        }
        srcTreeUri = tree;
        srcTreeName = where;
        sourceKind = "saf";
        rootDirScanned = "";
        final int token = ++scanToken;
        scanning = true;
        final boolean rec = subdirBox.isChecked();
        ui.post(new UiStatus(this, "正在扫描文件夹：" + where + " …"));
        log("扫描文件夹：" + where + (rec ? "（含子目录）" : "（仅当前目录）"));
        new Thread(new SafScanTask(this, token, tree, where, rec)).start();
    }

    void startRootScan(String path) {
        if (running) {
            toast("正在转换，请稍候");
            return;
        }
        sourceKind = "root";
        rootDirScanned = path;
        srcTreeUri = null;
        srcTreeName = "";
        final int token = ++scanToken;
        scanning = true;
        ui.post(new UiStatus(this, "准备通过 Root 扫描：" + path));
        new Thread(new RootScanTask(this, token, path, subdirBox.isChecked())).start();
    }

    void onSubdirToggled(boolean checked) {
        if (running) {
            return;
        }
        if ("saf".equals(sourceKind) && srcTreeUri != null) {
            startSafScan(srcTreeUri, srcTreeName);
        } else if ("root".equals(sourceKind) && !rootDirScanned.isEmpty()) {
            startRootScan(rootDirScanned);
        }
    }

    void onRootToggled(boolean checked) {
        rootRow.setVisibility(checked ? View.VISIBLE : View.GONE);
        if (checked) {
            log("Root 模式已开启：填好目录路径后点「扫描」，首次会弹出 su 授权请求，请在手机上点允许。");
        }
    }

    /** 通过 SAF 列出一个 tree 下的所有 .ncm（可选递归子目录）。 */
    static ArrayList<SourceItem> scanTree(ContentResolver cr, Uri treeUri, boolean recursive) throws Exception {
        ArrayList<SourceItem> out = new ArrayList<SourceItem>();
        String rootId = DocumentsContract.getTreeDocumentId(treeUri);
        ArrayDeque<String[]> stack = new ArrayDeque<String[]>();
        stack.push(new String[]{rootId, ""});
        String[] proj = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };
        while (!stack.isEmpty()) {
            String[] cur = stack.pop();
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, cur[0]);
            Cursor c = cr.query(children, proj, null, null, null);
            if (c == null) {
                continue;
            }
            try {
                int iId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int iName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int iMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                int iSize = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                if (iId < 0 || iName < 0) {
                    continue;
                }
                while (c.moveToNext()) {
                    String id = c.getString(iId);
                    String name = c.getString(iName);
                    if (id == null || name == null || name.isEmpty()) {
                        continue;
                    }
                    String mime = iMime >= 0 ? c.getString(iMime) : null;
                    long size = 0;
                    if (iSize >= 0 && !c.isNull(iSize)) {
                        try {
                            size = c.getLong(iSize);
                        } catch (Exception ignored) {
                        }
                    }
                    String rel = cur[1].isEmpty() ? name : (cur[1] + "/" + name);
                    boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                    if (isDir) {
                        if (recursive) {
                            stack.push(new String[]{id, rel});
                        }
                    } else if (name.toLowerCase(Locale.ROOT).endsWith(".ncm")) {
                        Uri doc = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                        out.add(SourceItem.fromSaf(doc, name, rel, size));
                    }
                }
            } finally {
                c.close();
            }
        }
        return out;
    }

    /** 采用一个输出目录。persist=true 时申请长期授权并记住，下次启动自动恢复。 */
    void adoptOutDir(Uri uri, boolean persist, boolean announce) {
        if (uri == null) {
            return;
        }
        if (persist) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                prefs.edit().putString(KEY_OUT_URI, uri.toString()).apply();
            } catch (Exception e) {
                log("提示：系统没有授予长期权限，本次仍可转换，但下次需要重新选择");
            }
            // 只保留最新一个授权，避免越攒越多
            if (treeUri != null && !treeUri.equals(uri)) {
                releasePersist(treeUri);
            }
        }
        treeUri = uri;
        treeName = friendlyTreeName(uri);
        parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                uri, DocumentsContract.getTreeDocumentId(uri));
        dirLabel.setText("输出目录：" + treeName);
        if (announce) {
            log("输出目录：" + treeName);
        }
        refreshExisting();
    }

    void releasePersist(Uri uri) {
        try {
            getContentResolver().releasePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
        }
    }

    /** 启动时恢复上次的输出目录；授权已失效则清掉记录。 */
    void restoreOutDir() {
        String saved = prefs.getString(KEY_OUT_URI, null);
        if (saved == null) {
            return;
        }
        Uri uri;
        try {
            uri = Uri.parse(saved);
        } catch (Exception e) {
            prefs.edit().remove(KEY_OUT_URI).apply();
            return;
        }
        boolean granted = false;
        try {
            for (UriPermission p : getContentResolver().getPersistedUriPermissions()) {
                if (p.getUri().equals(uri) && p.isWritePermission()) {
                    granted = true;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        if (!granted) {
            prefs.edit().remove(KEY_OUT_URI).apply();
            return;
        }
        try {
            adoptOutDir(uri, false, false);
            log("已恢复上次的输出目录：" + treeName);
        } catch (Exception e) {
            prefs.edit().remove(KEY_OUT_URI).apply();
            treeUri = null;
            parentDocUri = null;
            dirLabel.setText("未选择输出目录");
            log("上次的输出目录已不可用，请重新选择");
        }
    }

    void refreshExisting() {
        existing.clear();
        existingUris.clear();
        if (treeUri == null) {
            return;
        }
        try {
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, DocumentsContract.getTreeDocumentId(treeUri));
            Cursor c = getContentResolver().query(children,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null);
            if (c != null) {
                try {
                    int iId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                    while (c.moveToNext()) {
                        String n = c.getString(0);
                        if (n != null) {
                            existing.add(n);
                            if (iId >= 0) {
                                String id = c.getString(iId);
                                if (id != null) {
                                    existingUris.put(n, DocumentsContract.buildDocumentUriUsingTree(treeUri, id));
                                }
                            }
                        }
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void startConvert() {
        if (scanning) {
            toast("正在扫描，请稍候");
            return;
        }
        if (sources.isEmpty()) {
            toast("请先选择 .ncm 文件或文件夹");
            return;
        }
        if (treeUri == null || parentDocUri == null) {
            toast("请先选择输出目录");
            return;
        }
        refreshExisting();
        // 快照本轮开始前的目标目录内容：用于跳过已转换的输出，不受本轮新写文件影响。
        Set<String> dirSnapshot = new HashSet<String>(existing);
        Set<String> partialTargets = PartialOutputs.taggedTargets(dirSnapshot);
        if (!partialTargets.isEmpty()) {
            // 发现上次没正常收尾的输出：先让用户决定重转替换，还是跳过这些半成品。
            logPartialDetection(partialTargets);
            showPartialDialog(dirSnapshot, partialTargets);
            return;
        }
        beginConvert(dirSnapshot, partialTargets, false);
    }

    /** 记录检测到的未完成输出（带 .ncm2audio-part 标记的最终名）。 */
    private void logPartialDetection(Set<String> partialTargets) {
        List<String> names = new ArrayList<String>(partialTargets);
        Collections.sort(names);
        log("检测到 " + names.size() + " 个未完成的输出（带 " + PartialOutputs.TAG_SUFFIX + " 标记）：");
        int shown = Math.min(names.size(), 30);
        for (int i = 0; i < shown; i++) {
            log("   " + names.get(i));
        }
        if (names.size() > shown) {
            log("   … 另有 " + (names.size() - shown) + " 个");
        }
    }

    /** 弹窗询问如何处理未完成输出。buttons 用命名的静态类，避免 d8 匿名类 bug。 */
    private void showPartialDialog(final Set<String> dirSnapshot, final Set<String> partialTargets) {
        List<String> names = new ArrayList<String>(partialTargets);
        Collections.sort(names);
        StringBuilder msg = new StringBuilder();
        msg.append("目标目录里有 ").append(names.size())
                .append(" 个输出没正常收尾（发现 .ncm2audio-part 标记，上次转换可能是被强制中断的）：");
        int shown = Math.min(names.size(), 8);
        for (int i = 0; i < shown; i++) {
            msg.append("\n\n• ").append(names.get(i));
        }
        if (names.size() > shown) {
            msg.append("\n… 等共 ").append(names.size()).append(" 个");
        }
        msg.append("\n\n继续并替换：本次遇到对应输出时重新转换并覆盖半成品，完成后再移除标记。")
                .append("\n跳过半成品：保留这些标记和半成品，本次不转换、不覆盖它们，避免问题 NCM 反复中断。")
                .append("\n\n已正常完成的历史输出仍会自动跳过。");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("检测到未完成的输出")
                .setMessage(msg.toString())
                .setPositiveButton("继续并替换", new PartialChoice(this, dirSnapshot, partialTargets))
                .setNegativeButton("跳过半成品", new PartialChoice(this, dirSnapshot, partialTargets))
                .setNeutralButton("取消", new PartialChoice(this, dirSnapshot, partialTargets))
                .setCancelable(true)
                .create();
        partialDialog = dialog;
        dialog.show();
    }

    /**
     * 真正启动转换。dirSnapshot 是确认开始前目标目录的名字快照；partialTargets 是其中带标记的未完成输出。
     * replacePartials=true：遇到这些名字时重新写入替换；false：照旧跳过它们。
     */
    void beginConvert(Set<String> dirSnapshot, Set<String> partialTargets, boolean replacePartials) {
        if (running || scanning) {
            return;
        }
        // 标记文件自身不是输出；但带标记的最终名仍保留在 existing 集合里占位。
        Set<String> namesForPlan = PartialOutputs.existingForPlan(dirSnapshot);
        if (!partialTargets.isEmpty()) {
            log(replacePartials ? "处理方式：继续并替换半成品" : "处理方式：跳过半成品");
        }

        long total = 0;
        for (SourceItem s : sources) {
            total += s.size;
        }

        running = true;
        stopFlag = false;
        startBtn.setText("停止");
        progress.setProgress(0);

        ConvertTask task = new ConvertTask(this, new ArrayList<SourceItem>(sources),
                coverBox.isChecked(), tagBox.isChecked(), total,
                namesForPlan, partialTargets, replacePartials,
                new HashMap<String, Uri>(existingUris));
        new Thread(task).start();
    }

    // ── 工具方法 ──
    static String mimeOf(String fmt) {
        if ("flac".equals(fmt)) {
            return "audio/flac";
        }
        if ("mp3".equals(fmt)) {
            return "audio/mpeg";
        }
        if ("ogg".equals(fmt)) {
            return "audio/ogg";
        }
        if ("m4a".equals(fmt)) {
            return "audio/mp4";
        }
        return "application/octet-stream";
    }

    /** 把 tree URI 的文档 ID 变成可读名称，例如 primary:Download/MusicRW -> Download/MusicRW */
    static String friendlyTreeName(Uri tree) {
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            int colon = id.indexOf(':');
            return colon >= 0 ? id.substring(colon + 1) : id;
        } catch (Exception e) {
            return String.valueOf(tree);
        }
    }

    String displayName(Uri u) {
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    String n = c.getString(0);
                    if (n != null) {
                        c.close();
                        return n;
                    }
                }
                c.close();
            }
        } catch (Exception ignored) {
        }
        String p = u.getLastPathSegment();
        return p == null ? "unknown" : p;
    }

    long sizeOf(Uri u) {
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.SIZE},
                    null, null, null);
            if (c != null) {
                if (c.moveToFirst() && !c.isNull(0)) {
                    long v = c.getLong(0);
                    c.close();
                    return v;
                }
                c.close();
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    static String stripExt(String name) {
        if (name == null) {
            return "unknown";
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    static String errText(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    void log(String s) {
        ui.post(new UiAppend(this, s));
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams weightWrap(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ── 命名嵌套类（规避 d8 对匿名类的 bug） ──

    static final class ClickPickFiles implements View.OnClickListener {
        private final MainActivity a;

        ClickPickFiles(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onClick(View v) {
            a.doPickFiles();
        }
    }

    static final class ClickPickFolder implements View.OnClickListener {
        private final MainActivity a;

        ClickPickFolder(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onClick(View v) {
            a.doPickFolder();
        }
    }

    static final class ClickPickDir implements View.OnClickListener {
        private final MainActivity a;

        ClickPickDir(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onClick(View v) {
            a.doPickDir();
        }
    }

    static final class ClickScanRoot implements View.OnClickListener {
        private final MainActivity a;

        ClickScanRoot(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onClick(View v) {
            a.doScanRoot();
        }
    }

    static final class ClickStart implements View.OnClickListener {
        private final MainActivity a;

        ClickStart(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onClick(View v) {
            a.doStart();
        }
    }

    static final class ToggleSubdir implements CompoundButton.OnCheckedChangeListener {
        private final MainActivity a;

        ToggleSubdir(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            a.onSubdirToggled(isChecked);
        }
    }

    static final class ToggleRoot implements CompoundButton.OnCheckedChangeListener {
        private final MainActivity a;

        ToggleRoot(MainActivity a) {
            this.a = a;
        }

        @Override
        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            a.onRootToggled(isChecked);
        }
    }

    /** 「未完成输出」弹窗的按钮：继续并替换／跳过半成品／取消。 */
    static final class PartialChoice implements DialogInterface.OnClickListener {
        private final MainActivity a;
        private final Set<String> dirSnapshot;
        private final Set<String> partialTargets;

        PartialChoice(MainActivity a, Set<String> dirSnapshot, Set<String> partialTargets) {
            this.a = a;
            this.dirSnapshot = dirSnapshot;
            this.partialTargets = partialTargets;
        }

        @Override
        public void onClick(DialogInterface dialog, int which) {
            a.partialDialog = null;
            if (which == DialogInterface.BUTTON_POSITIVE) {
                a.beginConvert(dirSnapshot, partialTargets, true);
            } else if (which == DialogInterface.BUTTON_NEGATIVE) {
                a.beginConvert(dirSnapshot, partialTargets, false);
            } else {
                a.log("已取消：未开始转换");
            }
        }
    }

    static final class UiAppend implements Runnable {
        private final MainActivity a;
        private final String text;

        UiAppend(MainActivity a, String text) {
            this.a = a;
            this.text = text;
        }

        @Override
        public void run() {
            a.logView.append(text + "\n");
        }
    }

    static final class UiProgress implements Runnable {
        private final MainActivity a;
        private final long done;
        private final long total;

        UiProgress(MainActivity a, long done, long total) {
            this.a = a;
            this.done = done;
            this.total = total;
        }

        @Override
        public void run() {
            if (total > 0) {
                long p = done * 1000 / total;
                if (p > 1000) {
                    p = 1000;
                }
                a.progress.setProgress((int) p);
            }
        }
    }

    static final class UiStatus implements Runnable {
        private final MainActivity a;
        private final String text;

        UiStatus(MainActivity a, String text) {
            this.a = a;
            this.text = text;
        }

        @Override
        public void run() {
            a.status.setText(text);
        }
    }

    static final class UiDone implements Runnable {
        private final MainActivity a;
        private final int ok;
        private final int skipped;
        private final int fail;
        private final boolean stopped;

        UiDone(MainActivity a, int ok, int skipped, int fail, boolean stopped) {
            this.a = a;
            this.ok = ok;
            this.skipped = skipped;
            this.fail = fail;
            this.stopped = stopped;
        }

        @Override
        public void run() {
            a.running = false;
            a.startBtn.setText("开始转换");
            a.status.setText("完成：成功 " + ok + "，跳过 " + skipped + "，失败 " + fail);
            if (!stopped) {
                a.progress.setProgress(1000);
            }
            Toast.makeText(a, "完成，成功 " + ok + " 个，跳过 " + skipped + " 个",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** 一次扫描（SAF 或 Root）的结果，回到主线程更新界面。 */
    static final class UiScanDone implements Runnable {
        private final MainActivity a;
        private final int token;
        private final List<SourceItem> items;
        private final String where;

        UiScanDone(MainActivity a, int token, List<SourceItem> items, String where) {
            this.a = a;
            this.token = token;
            this.items = items;
            this.where = where;
        }

        @Override
        public void run() {
            if (token != a.scanToken) {
                return;
            }
            a.scanning = false;
            a.sources.clear();
            a.sources.addAll(items);
            int n = items.size();
            if (n == 0) {
                a.filesLabel.setText("没找到 .ncm 文件（" + where + "）");
                a.status.setText("扫描完成：没有 .ncm 文件");
                a.log("扫描完成：" + where + "，没有找到 .ncm 文件");
                return;
            }
            a.filesLabel.setText("已选 " + n + " 个 .ncm（" + where + "）");
            a.status.setText("扫描完成：找到 " + n + " 个 .ncm");
            a.log("扫描完成：" + where + "，找到 " + n + " 个 .ncm 文件");
            int shown = Math.min(n, 30);
            for (int i = 0; i < shown; i++) {
                a.log("   " + items.get(i).display);
            }
            if (n > shown) {
                a.log("   … 另有 " + (n - shown) + " 个");
            }
        }
    }

    static final class UiScanFail implements Runnable {
        private final MainActivity a;
        private final int token;
        private final String msg;

        UiScanFail(MainActivity a, int token, String msg) {
            this.a = a;
            this.token = token;
            this.msg = msg;
        }

        @Override
        public void run() {
            if (token != a.scanToken) {
                return;
            }
            a.scanning = false;
            String shown = msg.startsWith("扫描失败：") ? msg : "扫描失败：" + msg;
            a.log("✗ " + shown);
            a.status.setText("扫描失败");
            Toast.makeText(a, shown, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 按显示名排序。故意用裸类型 Comparator（不带泛型）：
     * 泛型接口会生成桥接方法，而这版 d8 遇到桥接方法也会抛同样的 NPE。
     */
    static final class ByDisplay implements Comparator {
        @Override
        public int compare(Object o1, Object o2) {
            SourceItem x = (SourceItem) o1;
            SourceItem y = (SourceItem) o2;
            return x.display.compareToIgnoreCase(y.display);
        }
    }

    /** SAF 目录扫描的后台任务。 */
    static final class SafScanTask implements Runnable {
        private final MainActivity a;
        private final int token;
        private final Uri tree;
        private final String where;
        private final boolean recursive;

        SafScanTask(MainActivity a, int token, Uri tree, String where, boolean recursive) {
            this.a = a;
            this.token = token;
            this.tree = tree;
            this.where = where;
            this.recursive = recursive;
        }

        @Override
        public void run() {
            try {
                ArrayList<SourceItem> items = scanTree(a.getContentResolver(), tree, recursive);
                Collections.sort(items, new ByDisplay());
                a.ui.post(new UiScanDone(a, token, items, where));
            } catch (Exception e) {
                a.ui.post(new UiScanFail(a, token, errText(e)));
            }
        }
    }

    /** Root 目录扫描的后台任务。 */
    static final class RootScanTask implements Runnable {
        private final MainActivity a;
        private final int token;
        private final String dir;
        private final boolean recursive;

        RootScanTask(MainActivity a, int token, String dir, boolean recursive) {
            this.a = a;
            this.token = token;
            this.dir = dir;
            this.recursive = recursive;
        }

        @Override
        public void run() {
            try {
                a.ui.post(new UiStatus(a, "正在请求 Root 权限（首次会在手机上弹出授权提示）…"));
                String id = RootShell.verify();
                a.log("✓ Root 已授权：" + id);
                a.ui.post(new UiStatus(a, "正在扫描：" + dir + " …"));
                List<String> all = RootShell.findFiles(dir, recursive);
                ArrayList<String> paths = new ArrayList<String>();
                for (int i = 0; i < all.size(); i++) {
                    String p = all.get(i);
                    if (p.toLowerCase(Locale.ROOT).endsWith(".ncm")) {
                        paths.add(p);
                    }
                }
                long[] sizes = RootShell.sizes(paths);
                ArrayList<SourceItem> items = new ArrayList<SourceItem>();
                for (int i = 0; i < paths.size(); i++) {
                    String p = paths.get(i);
                    String name = baseName(p);
                    String rel = relPath(dir, p);
                    items.add(SourceItem.fromRoot(p, name, rel, sizes[i]));
                }
                Collections.sort(items, new ByDisplay());
                a.ui.post(new UiScanDone(a, token, items, "Root：" + dir));
            } catch (Exception e) {
                a.ui.post(new UiScanFail(a, token, errText(e)));
            }
        }

        static String baseName(String p) {
            int i = p.lastIndexOf('/');
            return i >= 0 ? p.substring(i + 1) : p;
        }

        static String relPath(String dir, String p) {
            String d = dir.endsWith("/") ? dir : dir + "/";
            return p.startsWith(d) ? p.substring(d.length()) : p;
        }
    }

    /** 把进度回调转成 UI 任务。 */
    static final class ProgressReporter implements Converter.Progress {
        private final MainActivity a;
        private final long base;
        private final long total;
        private long lastPost;

        ProgressReporter(MainActivity a, long base, long total) {
            this.a = a;
            this.base = base;
            this.total = total;
        }

        @Override
        public void onProgress(long read, long totalIgnored) {
            long p = base + read;
            if (p - lastPost > 4L * 1024 * 1024) {
                lastPost = p;
                a.ui.post(new UiProgress(a, total > 0 ? p : 0, total));
            }
        }
    }

    /** 转换主循环。 */
    static final class ConvertTask implements Runnable {
        private final MainActivity a;
        private final List<SourceItem> batch;
        private final boolean wantCover;
        private final boolean wantTags;
        private final long grandTotal;
        private final OutputPlan plan;
        private final Set<String> partialTargets;
        private final boolean replacePartials;
        private final Map<String, Uri> urisAtStart;

        ConvertTask(MainActivity a, List<SourceItem> batch, boolean wantCover, boolean wantTags,
                    long grandTotal, Set<String> existingAtStart, Set<String> partialTargets,
                    boolean replacePartials, Map<String, Uri> urisAtStart) {
            this.a = a;
            this.batch = batch;
            this.wantCover = wantCover;
            this.wantTags = wantTags;
            this.grandTotal = grandTotal;
            this.plan = new OutputPlan(existingAtStart);
            this.partialTargets = partialTargets;
            this.replacePartials = replacePartials;
            this.urisAtStart = urisAtStart;
        }

        private Uri currentOut;
        private Uri currentTag;

        @Override
        public void run() {
            int ok = 0;
            int skipped = 0;
            int fail = 0;
            long doneBytes = 0;
            // 跳过半成品时，若某个源主干下的未完成输出数量不少于本批该主干的源数量，
            // 则这批同名源全部直接跳过，连源文件头部都不读取（防有问题的 NCM 再次引发问题）。
            Map<String, Integer> partialByStem = PartialOutputs.taggedCountByStem(partialTargets);
            Map<String, Integer> sourcesByStem = new HashMap<String, Integer>();
            for (int k = 0; k < batch.size(); k++) {
                String rawStem = stripExt(batch.get(k).name);
                String key = PartialOutputs.canonicalStem(rawStem);
                // 仅对本身不带重名后缀的源启用提前跳过；名字本身就带 " (2)" 的源
                // 不能确定是否属于该组，按正常流程探测格式后由 OutputPlan 精确分配槽位。
                if (key == null || !key.equals(rawStem)) {
                    continue;
                }
                Integer old = sourcesByStem.get(key);
                sourcesByStem.put(key, old == null ? 1 : old.intValue() + 1);
            }
            for (int i = 0; i < batch.size() && !a.stopFlag; i++) {
                SourceItem item = batch.get(i);
                String name = item.display;
                String stem = stripExt(item.name);
                long size = item.size;
                a.ui.post(new UiStatus(a, "处理中 " + (i + 1) + "/" + batch.size() + "：" + name));
                currentOut = null;
                currentTag = null;
                String stemKey = PartialOutputs.canonicalStem(stem);
                Integer partialCount = partialByStem.get(stemKey);
                Integer sourceCount = sourcesByStem.get(stemKey);
                if (!replacePartials && partialCount != null && sourceCount != null
                        && stemKey != null && stemKey.equals(stem)
                        && partialCount.intValue() >= sourceCount.intValue()) {
                    skipped++;
                    a.log("• " + name + "（未完成半成品，已跳过；未读取源文件）");
                    doneBytes += size;
                    if (grandTotal > 0) {
                        a.ui.post(new UiProgress(a, doneBytes, grandTotal));
                    } else {
                        a.ui.post(new UiProgress(a, i + 1, batch.size()));
                    }
                    continue;
                }
                try {
                    String fmt = probeFormat(a, item);
                    if (fmt == null) {
                        throw new IOException("不是有效的 .ncm 文件");
                    }
                    OutputPlan.Decision decision = plan.decide(stem + "." + fmt);
                    boolean isPartial = partialTargets.contains(decision.name);
                    boolean replace = PartialOutputs.replaceChosen(
                            decision, replacePartials, partialTargets);
                    if (decision.skip && !replace) {
                        // 目标目录已有对应输出（含历史重名后缀），不创建、不覆盖、不改写。
                        // 若它是上次被强杀留下的半成品且用户选择跳过，同样原样保留标记与数据。
                        skipped++;
                        a.log("• " + name + "  →  " + decision.name
                                + (isPartial ? "（未完成半成品，已跳过）" : "（已存在，跳过）"));
                    } else {
                        String outName = decision.name;
                        String tagName = PartialOutputs.tagName(outName);
                        Uri outUri;
                        if (replace) {
                            // 半成品占用的最终名：复用它的数据文件和已有标记，重新写入覆盖。
                            Uri existingTag = urisAtStart.get(tagName);
                            if (existingTag == null) {
                                throw new IOException("找不到未完成标记：" + tagName);
                            }
                            currentTag = existingTag;
                            outUri = urisAtStart.get(outName);
                            if (outUri == null) {
                                // 只有标记、数据文件没来得及创建：按原名新建。
                                outUri = DocumentsContract.createDocument(a.getContentResolver(),
                                        a.parentDocUri, mimeOf(fmt), outName);
                                if (outUri == null) {
                                    throw new IOException("无法在输出目录创建文件");
                                }
                            }
                        } else {
                            // 新输出：先打标记，再创建并写数据。中途被强杀时标记会留下。
                            Uri tagUri = DocumentsContract.createDocument(a.getContentResolver(),
                                    a.parentDocUri, "application/octet-stream", tagName);
                            if (tagUri == null) {
                                throw new IOException("无法创建未完成标记：" + tagName);
                            }
                            currentTag = tagUri;
                            outUri = DocumentsContract.createDocument(
                                    a.getContentResolver(), a.parentDocUri, mimeOf(fmt), outName);
                            if (outUri == null) {
                                throw new IOException("无法在输出目录创建文件");
                            }
                        }
                        currentOut = outUri;
                        if (replace) {
                            a.log("↻ " + name + "  →  " + outName + "（继续完成并替换半成品）");
                        }
                        ProgressReporter reporter = new ProgressReporter(a, doneBytes, grandTotal);
                        InputStream in = null;
                        OutputStream out = null;
                        try {
                            in = openSource(a, item);
                            out = replace
                                    ? a.getContentResolver().openOutputStream(outUri, "rwt")
                                    : a.getContentResolver().openOutputStream(outUri);
                            if (in == null || out == null) {
                                throw new IOException("无法打开文件流");
                            }
                            Converter.convert(in, out, wantCover, wantTags, size, reporter);
                            // 正常关闭成功才算写完整；close 抛异常会走 catch，仍视为失败。
                            out.close();
                            out = null;
                        } finally {
                            closeQuietly(in);
                            if (out != null) {
                                closeQuietly(out);
                            }
                        }
                        // 只有在整份数据写完并关闭之后，才移除未完成标记。
                        boolean tagRemoved = false;
                        try {
                            tagRemoved = DocumentsContract.deleteDocument(
                                    a.getContentResolver(), currentTag);
                        } catch (Exception ignored) {
                        }
                        if (!tagRemoved) {
                            throw new IOException("输出已写完但无法移除未完成标记");
                        }
                        currentTag = null;
                        currentOut = null;
                        ok++;
                        a.log(replace
                                ? "✓ " + name + "  →  " + outName + "（半成品已替换完成）"
                                : "✓ " + name + "  →  " + outName);
                    }
                } catch (Exception e) {
                    fail++;
                    a.log("✗ " + name + "：" + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " " + e.getMessage()));
                    // 可捕获的失败尽量清理数据和标记；删不掉数据时保留标记，下次仍能检测到。
                    cleanupIncomplete(a, currentOut, currentTag);
                    currentOut = null;
                    currentTag = null;
                }
                doneBytes += size;
                if (grandTotal > 0) {
                    a.ui.post(new UiProgress(a, doneBytes, grandTotal));
                } else {
                    a.ui.post(new UiProgress(a, i + 1, batch.size()));
                }
            }
            a.ui.post(new UiDone(a, ok, skipped, fail, a.stopFlag));
        }

        /**
         * 清理失败的半成品：先删数据文件；只有数据文件确实不存在/已删除时，才删未完成标记。
         * 若数据文件删不掉，则故意保留标记，使下一次启动仍能检测并让用户选择处理。
         */
        private static void cleanupIncomplete(MainActivity a, Uri outUri, Uri tagUri) {
            if (outUri != null) {
                boolean outGone = false;
                try {
                    outGone = DocumentsContract.deleteDocument(a.getContentResolver(), outUri);
                } catch (Exception ignored) {
                }
                if (!outGone) {
                    a.log("  提示：未能自动清理未完成的输出，保留标记以便下次检测");
                    return;
                }
            }
            if (tagUri != null) {
                try {
                    DocumentsContract.deleteDocument(a.getContentResolver(), tagUri);
                } catch (Exception ignored) {
                }
            }
        }

        private static void closeQuietly(Closeable c) {
            if (c != null) {
                try {
                    c.close();
                } catch (IOException ignored) {
                }
            }
        }

        /** 只读头部判断目标格式，不读音频数据。 */
        private static String probeFormat(MainActivity a, SourceItem item) throws IOException {
            InputStream in = null;
            try {
                in = openSource(a, item);
                return NcmHeader.read(in).format;
            } finally {
                closeQuietly(in);
            }
        }
    }

    /** 按来源打开源文件的输入流：SAF 走 ContentResolver，Root 走 su cat。 */
    static InputStream openSource(MainActivity a, SourceItem item) throws IOException {
        if (item.isRoot()) {
            return RootShell.open(item.rootPath);
        }
        InputStream in = a.getContentResolver().openInputStream(item.uri);
        if (in == null) {
            throw new IOException("无法读取文件");
        }
        return in;
    }
}
