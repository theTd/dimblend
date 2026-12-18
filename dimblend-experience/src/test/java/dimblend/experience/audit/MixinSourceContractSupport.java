package dimblend.experience.audit;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Test-side source scanners shared by the Mixin contract tests in {@code dimblend-experience}.
 * Headless JUnit never applies Mixins, so these static checks stand in for apply-time failures.
 */
public final class MixinSourceContractSupport {

    private MixinSourceContractSupport() {
    }

    /** Reads a main-source path relative to the module root, tolerating a repo-root working directory. */
    public static String readSource(String relativePath) throws IOException {
        Path moduleRoot = Path.of("").toAbsolutePath();
        Path direct = moduleRoot.resolve(relativePath);
        Path resolved = Files.isRegularFile(direct)
                ? direct
                : moduleRoot.resolve("dimblend-experience").resolve(relativePath);
        assertTrue(Files.isRegularFile(resolved), "missing source file: " + resolved);
        return Files.readString(resolved, StandardCharsets.UTF_8);
    }

    /** Removes line and block comments while preserving string literals and line structure. */
    public static String stripComments(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        int i = 0;
        int n = raw.length();
        while (i < n) {
            char c = raw.charAt(i);
            char next = i + 1 < n ? raw.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                while (i < n && raw.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i + 1 < n && !(raw.charAt(i) == '*' && raw.charAt(i + 1) == '/')) {
                    if (raw.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i += 2;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Returns the index of the closing delimiter matching the opener at {@code openIndex}. */
    public static int matching(String source, int openIndex, char open, char close) {
        int depth = 0;
        boolean inString = false;
        boolean inChar = false;
        for (int i = openIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (inChar) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '\'') {
                inChar = true;
            } else if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalArgumentException("unbalanced " + open + close + " in mixin source");
    }

    /**
     * Returns one violation per {@code @Inject} handler that does not declare a
     * {@code CallbackInfo} / {@code CallbackInfoReturnable} parameter. MixinExtras sugar
     * parameters ({@code @Share}, {@code @Local}, {@code @Coerce}) may follow the callback.
     */
    public static List<String> findInjectCallbackProblems(String strippedSource) {
        List<String> problems = new ArrayList<>();
        int cursor = 0;
        while (true) {
            int start = strippedSource.indexOf("@Inject", cursor);
            if (start < 0) {
                break;
            }
            int afterName = start + "@Inject".length();
            if (afterName < strippedSource.length()
                    && Character.isJavaIdentifierPart(strippedSource.charAt(afterName))) {
                cursor = afterName;
                continue;
            }
            int parenStart = strippedSource.indexOf('(', afterName);
            if (parenStart < 0) {
                break;
            }
            int annotationEnd = matching(strippedSource, parenStart, '(', ')');
            int pos = skipWhitespace(strippedSource, annotationEnd + 1);
            // Skip any stacked annotations between @Inject(...) and the return type.
            while (pos < strippedSource.length() && strippedSource.charAt(pos) == '@') {
                int nameEnd = pos + 1;
                while (nameEnd < strippedSource.length()
                        && (Character.isJavaIdentifierPart(strippedSource.charAt(nameEnd))
                        || strippedSource.charAt(nameEnd) == '.')) {
                    nameEnd++;
                }
                int next = skipWhitespace(strippedSource, nameEnd);
                if (next < strippedSource.length() && strippedSource.charAt(next) == '(') {
                    next = matching(strippedSource, next, '(', ')') + 1;
                }
                pos = skipWhitespace(strippedSource, next);
            }
            int paramsOpen = strippedSource.indexOf('(', pos);
            if (paramsOpen < 0) {
                break;
            }
            int methodNameStart = paramsOpen;
            while (methodNameStart > pos
                    && Character.isJavaIdentifierPart(strippedSource.charAt(methodNameStart - 1))) {
                methodNameStart--;
            }
            String methodName = strippedSource.substring(methodNameStart, paramsOpen).trim();
            int paramsClose = matching(strippedSource, paramsOpen, '(', ')');
            String params = strippedSource.substring(paramsOpen + 1, paramsClose);
            int bodyOpen = strippedSource.indexOf('{', paramsClose);
            if (bodyOpen < 0) {
                break;
            }
            List<String> paramList = splitTopLevelCommas(params);
            int callbackIndex = -1;
            for (int i = 0; i < paramList.size(); i++) {
                String type = parameterType(paramList.get(i));
                if ("CallbackInfo".equals(type) || "CallbackInfoReturnable".equals(type)) {
                    callbackIndex = i;
                }
            }
            boolean ok = callbackIndex >= 0;
            if (ok) {
                for (int i = callbackIndex + 1; i < paramList.size(); i++) {
                    String param = paramList.get(i).trim();
                    if (!(param.startsWith("@Share") || param.startsWith("@Local") || param.startsWith("@Coerce"))) {
                        ok = false;
                        break;
                    }
                }
            }
            if (!ok) {
                problems.add("line " + lineNumberAt(strippedSource, start) + ": @Inject handler "
                        + (methodName.isEmpty() ? "<unknown>" : methodName)
                        + " lacks a trailing CallbackInfo / CallbackInfoReturnable parameter");
            }
            cursor = bodyOpen + 1;
        }
        return problems;
    }

    private static int skipWhitespace(String code, int pos) {
        while (pos < code.length() && Character.isWhitespace(code.charAt(pos))) {
            pos++;
        }
        return pos;
    }

    private static List<String> splitTopLevelCommas(String params) {
        List<String> out = new ArrayList<>();
        int depthAngle = 0;
        int depthParen = 0;
        int depthBrace = 0;
        boolean inString = false;
        int start = 0;
        for (int i = 0; i < params.length(); i++) {
            char c = params.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '<') {
                depthAngle++;
            } else if (c == '>') {
                depthAngle = Math.max(0, depthAngle - 1);
            } else if (c == '(') {
                depthParen++;
            } else if (c == ')') {
                depthParen = Math.max(0, depthParen - 1);
            } else if (c == '{') {
                depthBrace++;
            } else if (c == '}') {
                depthBrace = Math.max(0, depthBrace - 1);
            } else if (c == ',' && depthAngle == 0 && depthParen == 0 && depthBrace == 0) {
                out.add(params.substring(start, i));
                start = i + 1;
            }
        }
        String tail = params.substring(start).trim();
        if (!tail.isEmpty()) {
            out.add(tail);
        }
        return out;
    }

    /** Extracts the simple type name of a parameter after removing annotations and modifiers. */
    private static String parameterType(String parameter) {
        String p = parameter.trim();
        while (p.startsWith("@")) {
            int i = 1;
            while (i < p.length() && (Character.isJavaIdentifierPart(p.charAt(i)) || p.charAt(i) == '.')) {
                i++;
            }
            while (i < p.length() && Character.isWhitespace(p.charAt(i))) {
                i++;
            }
            if (i < p.length() && p.charAt(i) == '(') {
                i = matching(p, i, '(', ')') + 1;
            }
            p = p.substring(i).trim();
        }
        p = p.replaceFirst("^(final\\s+)+", "");
        int space = p.indexOf(' ');
        String type = space >= 0 ? p.substring(0, space) : p;
        int angle = type.indexOf('<');
        if (angle >= 0) {
            type = type.substring(0, angle);
        }
        int dot = type.lastIndexOf('.');
        return dot >= 0 ? type.substring(dot + 1) : type;
    }

    private static int lineNumberAt(String text, int index) {
        int line = 1;
        for (int i = 0; i < index && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}