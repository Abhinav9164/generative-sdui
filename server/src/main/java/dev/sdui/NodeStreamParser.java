package dev.sdui;

import java.util.function.Consumer;

/**
 * Pulls complete node objects out of JSON that arrives in arbitrary chunks, so each node can be
 * rendered before the response finishes. A node is any object at nesting depth 2:
 * {"nodes": [ {node}, {node} ], "unsupported": [...]}.
 */
public class NodeStreamParser {
    private final Consumer<String> onNode;
    private final StringBuilder all = new StringBuilder();
    private int depth;
    private int start = -1;
    private boolean inString;
    private boolean escaped;

    public NodeStreamParser(Consumer<String> onNode) {
        this.onNode = onNode;
    }

    public void feed(String chunk) {
        for (int i = 0; i < chunk.length(); i++) {
            char c = chunk.charAt(i);
            all.append(c);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                if (c == '{' && depth == 2) start = all.length() - 1;
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (c == '}' && depth == 2 && start >= 0) {
                    onNode.accept(all.substring(start));
                    start = -1;
                }
            }
        }
    }

    public String fullText() {
        return all.toString();
    }
}
