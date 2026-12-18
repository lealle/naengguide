package com.example.project.arch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * 운영 코드에 System.out/System.err/printStackTrace 를 쓰지 않는다.
 * 콘솔 출력은 레벨·마스킹을 조절할 수 없어 영수증 내용, AI 원문 응답 같은 데이터가 그대로 남는다.
 * 로그는 slf4j(@Slf4j) 로.
 */
class NoStdoutLoggingTest {

    private static final Pattern FORBIDDEN =
            Pattern.compile("System[.]out[.]|System[.]err[.]|[.]printStackTrace[(]");

    @Test
    void 운영_코드에_콘솔_출력이_없다() throws IOException {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String code = lines.get(i).replaceAll("//.*$", "");
                    if (FORBIDDEN.matcher(code).find()) {
                        hits.add(f + ":" + (i + 1));
                    }
                }
            }
        }
        System.err.println("[NoStdoutLogging] hits=" + hits.size());
        assertThat(hits).as("콘솔 출력 위치").isEmpty();
    }
}
