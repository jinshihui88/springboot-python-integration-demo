package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.exception.BusinessException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 解析并校验 Python 脚本路径，防止通过脚本名做目录穿越。
 */
@Component
public class ScriptPathResolver {

    private static final Logger log = LoggerFactory.getLogger(ScriptPathResolver.class);

    /** 脚本名白名单：只允许字母、数字、下划线、短横线，且必须以 .py 结尾。 */
    private static final Pattern SCRIPT_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,64}\\.py$");

    private final PythonProperties properties;

    private volatile Path scriptsDir;

    public ScriptPathResolver(PythonProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void logEnvironment() {
        Path executable = Paths.get(properties.getExecutable());
        if (!Files.isRegularFile(executable)) {
            log.warn("未找到 Python 解释器: {}，方式一（ProcessBuilder）将无法使用，请检查 python.executable 配置", executable);
        } else {
            log.info("Python 解释器: {}", executable);
        }
        try {
            log.info("Python 脚本目录: {}", scriptsDir());
        } catch (Exception ex) {
            // 启动阶段只告警，真正调用脚本时再抛错
            log.warn("Python 脚本目录不可用: {}", ex.getMessage());
        }
    }

    /** 脚本目录是否可用。 */
    public boolean scriptsDirAvailable() {
        try {
            scriptsDir();
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    /** 返回解析后的脚本目录（绝对路径）。 */
    public Path scriptsDir() {
        Path resolved = scriptsDir;
        if (resolved == null) {
            synchronized (this) {
                resolved = scriptsDir;
                if (resolved == null) {
                    resolved = resolveScriptsDir();
                    scriptsDir = resolved;
                }
            }
        }
        return resolved;
    }

    /**
     * 校验脚本名并返回脚本绝对路径。
     *
     * @throws BusinessException 脚本名非法或脚本不存在
     */
    public Path resolve(String scriptName) {
        if (scriptName == null || !SCRIPT_NAME.matcher(scriptName).matches()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "脚本名非法: " + scriptName);
        }
        Path dir = scriptsDir();
        Path target = dir.resolve(scriptName).normalize();
        if (!target.startsWith(dir)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "脚本路径越界: " + scriptName);
        }
        if (!Files.isRegularFile(target)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Python 脚本不存在: " + target);
        }
        return target;
    }

    private Path resolveScriptsDir() {
        String configured = properties.getScriptsDir();
        Path configuredPath = Paths.get(configured);
        List<Path> candidates = new ArrayList<>();

        if (configuredPath.isAbsolute()) {
            candidates.add(configuredPath);
        } else {
            Path userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
            candidates.add(userDir.resolve(configuredPath));

            Path codeDir = codeSourceDir();
            if (codeDir != null) {
                candidates.add(codeDir.resolve(configuredPath));
                Path parent = codeDir.getParent();
                if (parent != null) {
                    candidates.add(parent.resolve(configuredPath));
                    Path grandParent = parent.getParent();
                    if (grandParent != null) {
                        candidates.add(grandParent.resolve(configuredPath));
                    }
                }
            }
        }

        for (Path candidate : candidates) {
            Path normalized = candidate.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized)) {
                return normalized;
            }
        }
        throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "未找到 Python 脚本目录: " + configured + "，已尝试: " + candidates);
    }

    private Path codeSourceDir() {
        try {
            CodeSource codeSource = ScriptPathResolver.class.getProtectionDomain().getCodeSource();
            if (codeSource == null || codeSource.getLocation() == null) {
                return null;
            }
            URL location = codeSource.getLocation();
            if (!"file".equalsIgnoreCase(location.getProtocol())) {
                // 以 fat jar 方式运行时，代码位置可能是 jar:nested:... 形式，无法转换为文件路径
                return null;
            }
            Path path = Paths.get(location.toURI()).toAbsolutePath().normalize();
            return Files.isDirectory(path) ? path : path.getParent();
        } catch (Exception ex) {
            log.debug("无法获取代码位置: {}", ex.getMessage());
            return null;
        }
    }
}
