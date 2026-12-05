package dev.sdui;

import java.util.Map;

/** One element of a screen. The root has an empty parent. */
public record UiNode(String id, String parent, String type, Map<String, Object> props) {}
