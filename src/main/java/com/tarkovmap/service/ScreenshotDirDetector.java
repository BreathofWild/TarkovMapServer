package com.tarkovmap.service;

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 自动识别塔科夫截图目录：
 * 游戏截图默认写到"文档\Escape from Tarkov\Screenshots"（文档可能被重定向到 OneDrive/自定义路径），
 * 通过 PowerShell 取 Known Folder 保证拿到真实路径；另扫各盘根与 Steam 截图目录作为候选。
 */
@Service
public class ScreenshotDirDetector {

    private static final Logger log = LoggerFactory.getLogger(ScreenshotDirDetector.class);
    private static final String GAME_REL = "Escape from Tarkov/Screenshots";
    private static final String EFT_STEAM_APPID = "440900";
    private static final int SCAN_LIMIT = 300;

    public record Candidate(String path, boolean exists, int coordFiles,
                            String source, boolean supported, String note) {
    }

    public List<Candidate> detect() {
        LinkedHashSet<String> gameDirs = new LinkedHashSet<>();

        String knownDocs = ps("[Environment]::GetFolderPath('MyDocuments')");
        addGameDir(gameDirs, knownDocs);
        addGameDir(gameDirs, System.getProperty("user.home") + File.separator + "Documents");
        for (File root : File.listRoots()) {
            addGameDir(gameDirs, root.getPath());
        }

        List<Candidate> out = new ArrayList<>();
        for (String dir : gameDirs) {
            out.add(inspect(dir, "game", true, ""));
        }

        String steam = ps("(Get-ItemProperty 'HKCU:\\Software\\Valve\\Steam' -ErrorAction SilentlyContinue).SteamPath");
        if (steam != null && !steam.isBlank()) {
            String base = steam.trim().replace('/', File.separatorChar);
            Path remote = Paths.get(base, "userdata");
            try (DirectoryStream<Path> users = Files.newDirectoryStream(remote)) {
                for (Path user : users) {
                    Path shots = user.resolve("760").resolve("remote").resolve(EFT_STEAM_APPID)
                            .resolve("screenshots");
                    if (Files.isDirectory(shots)) {
                        out.add(inspect(shots.toString(), "steam", false,
                                "Steam 截图文件名不带坐标，无法定位"));
                    }
                }
            } catch (Exception e) {
                log.debug("steam scan failed: {}", e.toString());
            }
        }

        out.sort((a, b) -> Boolean.compare(b.supported(), a.supported()));
        return out;
    }

    private void addGameDir(LinkedHashSet<String> set, String base) {
        if (base == null || base.isBlank()) {
            return;
        }
        String p = base.trim().replace('/', File.separatorChar);
        set.add(Paths.get(p, GAME_REL).toString());
    }

    private Candidate inspect(String path, String source, boolean coordSupport, String note) {
        Path dir = Paths.get(path);
        boolean exists = Files.isDirectory(dir);
        int coord = 0;
        if (exists && coordSupport) {
            coord = countCoordFiles(dir);
        }
        boolean supported = exists && (!coordSupport || coord > 0);
        return new Candidate(path, exists, coord, source, supported, note);
    }

    private int countCoordFiles(Path dir) {
        int n = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.png")) {
            for (Path p : stream) {
                if (ScreenshotParser.looksLikeScreenshot(p.getFileName().toString())) {
                    if (++n >= SCAN_LIMIT) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            return 0;
        }
        return n;
    }

    /** 执行 PowerShell 表达式并返回 UTF-8 文本（base64 中转避免编码问题），失败返回 null。 */
    private String ps(String expr) {
        String cmd = "[Console]::OutputEncoding=[Text.Encoding]::UTF8; "
                + "try { [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(("
                + expr + " | Out-String).Trim())) } catch { '' }";
        try {
            Process p = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-Command", cmd)
                    .redirectErrorStream(false).start();
            if (!p.waitFor(8, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            byte[] out = p.getInputStream().readAllBytes();
            String b64 = new String(out, java.nio.charset.StandardCharsets.US_ASCII).trim();
            if (b64.isEmpty() || p.exitValue() != 0) {
                return null;
            }
            return new String(Base64.getDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.debug("powershell query failed: {}", e.toString());
            return null;
        }
    }
}
