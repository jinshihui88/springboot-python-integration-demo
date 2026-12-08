package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.exception.PythonCallException;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 汇总 Python 运行环境信息，供健康检查接口使用。
 */
@Service
public class PythonEnvironmentService {

    private final PythonProperties properties;

    private final ScriptPathResolver scriptResolver;

    private final PythonHttpService httpService;

    public PythonEnvironmentService(PythonProperties properties,
                                    ScriptPathResolver scriptResolver,
                                    PythonHttpService httpService) {
        this.properties = properties;
        this.scriptResolver = scriptResolver;
        this.httpService = httpService;
    }

    public Map<String, Object> check() {
        Map<String, Object> result = new LinkedHashMap<>();

        Path executable = Paths.get(properties.getExecutable());
        result.put("executable", executable.toString());
        result.put("executableAvailable", Files.isRegularFile(executable));

        boolean scriptsAvailable = scriptResolver.scriptsDirAvailable();
        result.put("scriptsDir", scriptsAvailable ? scriptResolver.scriptsDir().toString() : properties.getScriptsDir());
        result.put("scriptsDirAvailable", scriptsAvailable);

        result.put("serviceBaseUrl", properties.getService().getBaseUrl());
        try {
            result.put("serviceReachable", true);
            result.put("serviceDetail", httpService.health());
        } catch (PythonCallException ex) {
            result.put("serviceReachable", false);
            result.put("serviceDetail", ex.getMessage());
        }
        return result;
    }
}
