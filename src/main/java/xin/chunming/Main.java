package xin.chunming;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.ScreenshotCaret;
import com.microsoft.playwright.options.WaitUntilState;

import okhttp3.*;
import okhttp3.Request;
import okhttp3.Response;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * 支持3种模式
 * 1、普通模式 通过书id枚举二维码资源
 * 2、普通模式通过书id枚举二维码资源 初次抓取完成后 再次尝试抓取第一次失败的资源
 * 3、配置抓取模式（进阶）,读取detailurl.txt,逐个根据文件里url下载资源 失败条目记录到detailurlfail.txt
 * 配置抓取模式下 detailurl.txt格式: https://abooks.hep.com.cn/resource/detail? 或 https://abooks.hep.com.cn/resource/detail?dirId=[xxx]&projectId=[xxx]&resourceId=[xxx] 每行一个 放到项目目录下
 */
public class Main {
    private static boolean retry = false;
    /**
     *模式1、2 切换开关  普通模式下, 初次抓取完成后,改成true 会再次尝试抓取第一次失败的资源
     */
    private static boolean read_urlDetailTXT = true;
    /**
     * 模式3开关: （配置抓取模式） 此值默认false ,改成true:进入模式3:读取detailurl.txt,逐个根据文件里url下载资源  失败条目记录到detailurlfail.txt
     */
    private static boolean headLess = true;
    /**
     * 改成false 可实时看到浏览器画面
     */
    private static int start = 150;
    /**
     * 普通模式下有效 枚举资源id起始
     */
    private static int end = 300;
    /**
     * 普通模式下有效 枚举资源id结束值
     */
    private static String baseUrl = "https://abooks.hep.com.cn/53322/";
    /**
     *                                 1、改这里 控制书id
     */
    private static String baseDir = "output990";
    /**
     * 2、改这里 控制输出目录的名称 在项目目录下 文件夹不存在会自动创建
     */

    // ─── 配置区 ───────────────────────────────────────────────
    private static final int PDF = 0;
    private static final int ERR = 3;
    private static final int PAGE_WAIT_MS = 1500;
    private static final int PPT = 1;
    private static final int DOC = 2;
    private static final int RENDER_WAIT_MS = 2200;
    private static final int DEVICE_SCALE = 2;
    private static final String IFRAME_SELECTOR = "#office-iframe";
    private static final String PDF_PAGE_SEL = ".pdf-page";
    private static final String PPT_PAGE_SEL = ".thumbnail_slide";
    private static final String WORD_PAGE_SEL = ".canvas-unit";
    public static final String statePath = "state.json";

    public static void main(String[] args) throws Exception {
        System.out.println("+++++++++ 高教社资源提取工具 (2、下载模块)+++++++++ V2.0 by 猫小咪 Thanks to Claude!");
        System.err.println("免责声明: 资源版权属于高教社, 请勿滥用本工具进行盗版 爬虫 分发 否则后果自负!");
        Files.createDirectories(Paths.get(baseDir));

        ArrayList<String> detailStrings = new ArrayList<>();
        if (read_urlDetailTXT) {
            try (BufferedReader bufferedReader = Files.newBufferedReader(Paths.get("detailurl.txt"), StandardCharsets.UTF_8)) {
                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty() && !detailStrings.contains(trimmed)) {
                        detailStrings.add(trimmed);
                    }
                }
            }
        }

        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions()
                            .setHeadless(headLess)
                            .setArgs(Arrays.asList(
                                    "--disable-blink-features=AutomationControlled",
                                    "--ignore-certificate-errors"
                            ))
            );

            if (retry && !read_urlDetailTXT) {
                ArrayList<String> integers = new ArrayList<>();
                File file = new File(baseDir);
                if (file.exists() && file.isDirectory()) {
                    File[] files = file.listFiles();
                    if (files != null) {
                        for (File sub : files) {
                            if (sub.isDirectory()) {
                                boolean isEmpty = true;
                                File[] subFiles = sub.listFiles();
                                if (subFiles != null) {
                                    for (File sf : subFiles) {
                                        if (!sf.getName().startsWith(".") && sf.isFile()) {
                                            isEmpty = false;
                                            break;
                                        }
                                    }
                                }
                                if (isEmpty) {
                                    integers.add(sub.getPath());
                                }
                            }
                        }
                    }
                }
                for (String path : integers) {
                    System.out.println(path);
                }
                System.out.println("ALL: " + integers.size());
                for (String s : integers) {
                    String s1 = Paths.get(s).getFileName().toString();
                    System.out.println(s1);
                    try {
                        int i1 = Integer.parseInt(s1);
                        String saveDir = baseDir + "/" + i1;
                        Files.createDirectories(Paths.get(saveDir));
                        extracted(browser, baseUrl, i1, saveDir);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            } else {
                if (read_urlDetailTXT) {
                    start = 0;
                    end = detailStrings.size();
                }
                for (int i = start; i < end; i++) {
                    String saveDir = baseDir + "/" + i;
                    Files.createDirectories(Paths.get(saveDir));

                    if (read_urlDetailTXT) {
                        extracted(browser, detailStrings.get(i), i, saveDir);
                    } else {
                        extracted(browser, baseUrl, i, saveDir);
                    }
                }
            }

            browser.close();
        }
    }

    private static void extracted(Browser browser, String baseUrl, int i, String saveDir) {
        Browser.NewContextOptions options = new Browser.NewContextOptions()
                .setViewportSize(1920, 1080)
                .setDeviceScaleFactor(DEVICE_SCALE)
                .setIgnoreHTTPSErrors(true)
                .setAcceptDownloads(true);

        if (Files.exists(Paths.get(statePath))) {
            options.setStorageStatePath(Paths.get(statePath));
        }

        BrowserContext context = browser.newContext(options);
        try {
            if (read_urlDetailTXT) {
                captureDocument(context, baseUrl, saveDir);
            } else {
                captureDocument(context, baseUrl + i, saveDir);
            }
        } finally {
            context.close();
        }
    }

// ─── 主流程 ───────────────────────────────────────────────

    private static boolean isValidHttpUrl(String url) {
        if (url == null) return false;
        String u = url.trim();
        return (u.startsWith("http://") || u.startsWith("https://"))
                && !u.startsWith("chrome-error://")
                && !u.equals("about:blank");
    }

    private static void captureDocument(BrowserContext context, String url, String savePath) {
        if (!isValidHttpUrl(url)) {
            System.err.println("跳过无效 URL: " + url);
            return;
        }

        Page page = context.newPage();
        page.setDefaultTimeout(30000);
        page.setDefaultNavigationTimeout(30000);

        page.onRequestFailed(request -> {
            if (request.isNavigationRequest()) {
                System.err.println("导航请求失败: " + request.url() + " | 原因: " + request.failure());
            }
        });

        try {
            System.out.println("正在打开: " + url);
            page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            try {
                page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(10000));
            } catch (TimeoutError ignored) {
            }
            page.waitForTimeout(PAGE_WAIT_MS);

            if (!isValidHttpUrl(page.url())) {
                System.err.println("主页面加载异常，当前地址: " + page.url());
                return;
            }

// 1. 尝试点击全屏/展开按钮（先等待动态 DOM 出现）
            Thread.sleep(5000);
            tryClickFullScreen(page);

// 2. 查找文档 iframe（不再使用 static 全局变量传递 URL）
            Frame immFrame = findTargetFrame(page, savePath);
            if (immFrame != null) {
                String targetFrameUrl = immFrame.url();
// 仅当目标 frame 是独立可跳转的外部 http(s) 地址且非当前主页面 URL 时再直接打开
                if (isValidHttpUrl(targetFrameUrl)
                        && !targetFrameUrl.equals(page.url())
                        && (targetFrameUrl.contains("imm.aliyuncs.com") || targetFrameUrl.contains("office-cn"))) {
                    System.out.println("直接导航到文档 frame: " + targetFrameUrl);
                    page.navigate(targetFrameUrl, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
                    try {
                        page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(10000));
                    } catch (TimeoutError ignored) {
                    }
                    Thread.sleep(5000);
                    if (!isValidHttpUrl(page.url())) {
                        System.err.println("文档 frame 跳转后处于错误页: " + page.url());
                        return;
                    }
// navigate 之后旧 Frame 死亡，主页面即目标文档
                    immFrame = page.mainFrame();
                }
            } else {
                System.err.println("未找到文档 iframe, 尝试检测视频或主页面元素");
            }

            Thread.sleep(2000);

            int pptCount = 0;
            int pdfCount = 0;
            int wordCount = 0;
            if (immFrame != null) {
                pptCount = immFrame.locator(PPT_PAGE_SEL).count();
                pdfCount = immFrame.locator(PDF_PAGE_SEL).count();
                wordCount = immFrame.locator(WORD_PAGE_SEL).count();
            }

            boolean isVideo = page.locator("video").count() > 0;
            System.out.printf("PDF页: %dWord页: %dPPT页: %d视频: %b%n",
                    pdfCount, wordCount, pptCount, isVideo);

            if (isVideo) {
                Locator video = page.locator("video").first();
                String src = video.getAttribute("src");
                if (src == null || src.isBlank()) {
                    Locator sourceTag = video.locator("source").first();
                    if (sourceTag.count() > 0) {
                        src = sourceTag.getAttribute("src");
                    }
                }
                if (isValidHttpUrl(src)) {
                    System.out.println("检测到视频: " + src);
                    downloadFileSync(src, new File(savePath + File.separator + UUID.randomUUID().toString().replace("-", "") + ".mp4"));
                } else {
                    System.err.println("检测到 video 标签但未获取到有效 src: " + src);
                }
            } else if (pdfCount > 0) {
                capturePdfMode(page, immFrame, savePath);
            } else if (wordCount > 0) {
                captureWordMode(page, immFrame, savePath);
            } else if (pptCount > 0) {
                capturePptMode(page, immFrame, savePath);
            } else if (immFrame != null && immFrame.url().contains("hep5")) {
                System.out.println("尝试 h5 动画");
                try {
                    AnimationMirror.saving(immFrame.url(), savePath, statePath);
                } catch (Exception e) {
                    System.err.println("H5 动画保存失败: " + e.getMessage());
                }
            } else {
                System.err.println("未知结构，跳过: " + url);
                if (read_urlDetailTXT){//模式3下记录失败
                    File file = new File("detailurlfail.txt");
                    BufferedWriter bufferedWriter = new BufferedWriter(new FileWriter(file));
                    bufferedWriter.write(url);
                    bufferedWriter.flush();
                    bufferedWriter.close();
                }
            }

            System.out.printf("PDF页检测: %dWord页检测: %d%n", pdfCount, wordCount);

        } catch (Exception e) {
            System.err.println("捕获文档时出错: " + e.getMessage());
            e.printStackTrace();
        } finally {
            if (!page.isClosed()) {
                page.close();
            }
        }
    }

// ─── PDF 模式：逐页滚动截图 ────────────────────────────────

    private static void capturePdfMode(Page page, Frame frame, String savePath) throws InterruptedException {
        System.out.println("=== PDF 模式，边滚边截 ===");

        Set<Integer> savedIndices = new HashSet<>();
        int savedCount = 0;
        int noNewPageRounds = 0;

        for (int round = 0; round < 1000; round++) {
            @SuppressWarnings("unchecked")
            List<Object> visibleIndices = (List<Object>) frame.evaluate("""
                    () => {
                    const units = document.querySelectorAll('.pdf-page');
                    const result = [];
                    units.forEach((u, i) => {
                    if (u.children.length > 0) result.push(i);
                    });
                    return result;
                    }
                    """);

            boolean extractedNew = false;
            for (Object idxObj : visibleIndices) {
                int idx = ((Number) idxObj).intValue();
                if (savedIndices.contains(idx)) continue;

                Thread.sleep(1800);
                try {
                    Locator p = frame.locator(PDF_PAGE_SEL).nth(idx);
                    String fileName = String.format("%s/page_%03d.png", savePath, idx);
                    p.screenshot(new Locator.ScreenshotOptions().setPath(Paths.get(fileName)));
                    savedIndices.add(idx);
                    savedCount++;
                    extractedNew = true;
                    System.out.printf("PDF 第 %d 页完成（已保存 %d 页）%n", idx + 1, savedCount);
                } catch (Exception e) {
                    System.err.printf("PDF 第 %d 页截图失败: %s%n", idx + 1, e.getMessage());
                }
            }

            if (!extractedNew) {
                noNewPageRounds++;
                if (noNewPageRounds >= 2) {
                    System.out.println("连续 2 次无新页面，结束。共保存 " + savedCount + " 页");
                    break;
                }
            } else {
                noNewPageRounds = 0;
            }

            frame.evaluate("""
                    () => {
                    const el = document.querySelector('#workspace') || document.documentElement;
                    el.scrollBy({ top: 600, behavior: 'smooth' });
                    }
                    """);
            page.waitForTimeout(800);
        }
    }

    private static void capturePptMode(Page page, Frame frame, String savePath) throws Exception {
        System.out.println("=== PPT 局部截图模式 (所见即所得) ===");

        int totalPages = frame.locator(PPT_PAGE_SEL).count();
        Files.createDirectories(Paths.get(savePath));

        Set<String> processedPages = new HashSet<>();
        int savedCount = 0;
        int noNewRounds = 0;

        frame.evaluate("() => { (document.querySelector('#thumbnail') || document.documentElement).scrollTop = 0; }");
        page.waitForTimeout(1000);

        for (int round = 0; round < 500; round++) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> visibleSlides = (List<Map<String, Object>>) frame.evaluate("""
                    () => Array.from(document.querySelectorAll('.thumbnail_slide:not(.hidden-svg)'))
                    .map(s => {
                    const idxEl = s.querySelector('.page_index');
                    return idxEl ? { id: idxEl.innerText.trim() } : null;
                    })
                    .filter(Boolean)
                    """);

            boolean extractedNew = false;

            for (Map<String, Object> thumbData : visibleSlides) {
                String pageId = (String) thumbData.get("id");
                if (pageId == null || pageId.isEmpty() || processedPages.contains(pageId)) continue;

                System.out.println("正在截取第 " + pageId + " 页...");

                frame.evaluate("""
                        (id) => {
                        const p = Array.from(document.querySelectorAll('.page_index'))
                        .find(el => el.innerText.trim() === id);
                        if (p) {
                        const thumb = p.closest('.thumbnail_slide');
                        const event = new MouseEvent('mousedown', { bubbles: true, cancelable: true, button: 0 });
                        (thumb.querySelector('.page_detail') || thumb).dispatchEvent(event);
                        }
                        }
                        """, pageId);

                page.waitForTimeout(2000);

                Locator mainSvgContainer = frame.locator("#uil-content svg").first();
                if (mainSvgContainer.isVisible()) {
                    String fileName = String.format("%s/page_%03d.png", savePath, Integer.parseInt(pageId));
                    mainSvgContainer.screenshot(new Locator.ScreenshotOptions()
                            .setPath(Paths.get(fileName))
                            .setCaret(ScreenshotCaret.HIDE)
                            .setOmitBackground(false)
                    );
                    savedCount++;
                    extractedNew = true;
                    System.out.printf("已截图: 第 %s 页 (%d/%d)%n", pageId, savedCount, totalPages);
                } else {
                    System.err.printf("第 %s 页大图未可见，跳过%n", pageId);
                }

                processedPages.add(pageId);
            }

            if (savedCount >= totalPages) {
                break;
            }

            if (!extractedNew) {
                noNewRounds++;
                if (noNewRounds >= 5) {
                    System.out.println("连续 5 轮无新页面，提前结束 PPT 抓取");
                    break;
                }
            } else {
                noNewRounds = 0;
            }

            frame.evaluate("() => { (document.querySelector('#thumbnail') || document.documentElement).scrollBy(0, 600); }");
            page.waitForTimeout(800);
        }
    }

// ─── Word 模式：直接从 SVG DOM 提取 PNG ─────────

    private static void captureWordMode(Page page, Frame frame, String savePath) {
        try {
            WordCapture.capture(page, frame, Paths.get(savePath));
        } catch (Exception e) {
            System.err.println("Word 捕获失败: " + e.getMessage());
            e.printStackTrace();
        }
    }

// ─── 工具方法 ─────────────────────────────────────────────

    private static void tryClickFullScreen(Page page) {
        try {
            Locator btn = page.locator("a:has-text('点击全屏查看')");
            int count = btn.count();
            System.out.println("全屏按钮数量: " + count);
            if (count > 0 && btn.first().isVisible()) {
                btn.first().click();
                page.waitForTimeout(2200);
                System.out.println("已点击全屏按钮");
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * 查找文档 iframe，严格过滤 chrome-error:// 与 about:blank
     */
    private static Frame findTargetFrame(Page page, String savePath) {
        List<Frame> frames = page.frames();
        for (Frame f : frames) {
            System.out.printf("frame: name=%-15s url=%s%n", f.name(), f.url());
        }

// 1. 优先匹配阿里云 IMM office
        for (Frame f : frames) {
            String u = f.url();
            if (isValidHttpUrl(u) && (u.contains("imm.aliyuncs.com") || u.contains("office-cn"))) {
                System.out.println("找到目标 frame: " + u);
                return f;
            }
        }

// 2. 匹配首个有效的子 frame（跳过主 frame、chrome-error:// 和 about:blank）
        for (int i = 1; i < frames.size(); i++) {
            Frame candidate = frames.get(i);
            String u = candidate.url();
            if (!isValidHttpUrl(u)) {
                System.err.println("忽略无效子 frame: " + u);
                continue;
            }
            System.out.println("降级使用子 frame: " + u);
            if (u.contains("html") && u.contains("Expires") && savePath != null) {
                downloadFileSync(u, new File(savePath + File.separator + UUID.randomUUID().toString().replace("-", "") + ".html"));
                System.out.println("downloaded pure html file");
            }
            return candidate;
        }

        return null;
    }

    public static OkHttpClient getUnsafeOkHttpClient() {
        try {
            final TrustManager[] trustAllCerts = new TrustManager[]{
                    new X509TrustManager() {
                        @Override
                        public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        }

                        @Override
                        public X509Certificate[] getAcceptedIssuers() {
                            return new X509Certificate[]{};
                        }
                    }
            };

            final SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAllCerts, new java.security.SecureRandom());

            return new OkHttpClient.Builder()
                    .sslSocketFactory(sslContext.getSocketFactory(), (X509TrustManager) trustAllCerts[0])
                    .hostnameVerifier((hostname, session) -> true)
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(120, TimeUnit.SECONDS)
                    .build();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 同步下载文件，防止异步回调未结束时 main 或 context 提前关闭
     */
    public static void downloadFileSync(String url, File saveFile) {
        OkHttpClient client = getUnsafeOkHttpClient();
        Request request = new Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36")
                .header("Referer", "https://abooks.hep.com.cn/")
                .header("Sec-Fetch-Site", "same-site")
                .header("sec-fetch-dest", "video")
                .header("sec-ch-ua", "\"Google Chrome\";v=\"147\", \"Not.A/Brand\";v=\"8\", \"Chromium\";v=\"147\"")
                .header("sec-ch-ua-platform", "\"macOS\"")
                .header("Sec-Fetch-Mode", "no-cors")
                .header("Connection", "keep-alive")
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("Unexpected code " + response);
            }
            try (InputStream is = response.body().byteStream();
                 FileOutputStream fos = new FileOutputStream(saveFile)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, len);
                }
                fos.flush();
            }
            System.out.println("下载完成: " + saveFile.getAbsolutePath());
        } catch (IOException e) {
            System.err.println("下载失败 (" + url + "): " + e.getMessage());
            e.printStackTrace();
        }
    }
}