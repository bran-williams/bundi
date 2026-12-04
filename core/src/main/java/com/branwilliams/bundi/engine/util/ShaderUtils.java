package com.branwilliams.bundi.engine.util;

import com.branwilliams.bundi.engine.shader.patching.ShaderPatch;

import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author Brandon
 * @since January 05, 2020
 */
public class ShaderUtils {

    private static final Pattern C_STYLE_COMMENT_PATTERN = Pattern.compile("\\/\\*(.*)\\*\\/");

    /**
     * Creates a GLSL layout with the location qualifier.
     *
     * @param location the value for the location qualifier. must be an integer.
     * @param code the code following this layout declaration.
     *
     * @return A GLSL layout declaration with location=someValue.
     * */
    public static String createLayout(int location, String code) {
        return String.format("layout (location = %s) %s\n", location, code);
    }

    public static String addDefines(String code, String defines) {
        int firstNewlineIndex = code.indexOf("\n");

        String versionDefine = code.substring(0, firstNewlineIndex);
        code = code.substring(firstNewlineIndex);

        return versionDefine + "\n" + defines + "\n" + code;
    }

    /**
     * Replaces comments within some code using a function to provide the new value. A regex for said comment will be
     * applied to each comment found by an initial regex pattern which searches for every c-style comment.
     *
     * @param code The code to modify.
     * @param commentRegex The regex pattern used to identify a comment in need of replacement.
     * @param commentModifier The function which replaces a comment.
     *
     * @return The modified code.
     * */
    public static String replaceComment(String code, String commentRegex, Function<String, String> commentModifier) {
        Matcher commentMatcher = C_STYLE_COMMENT_PATTERN.matcher(code);
        if (!commentMatcher.find()) {
            throw new IllegalStateException("No match found");
        }

        Pattern commentPattern = Pattern.compile(commentRegex);

        for (int i = 0; i < commentMatcher.groupCount(); i++) {
            String text = commentMatcher.group(i);
            if (commentPattern.matcher(text).find()) {
                code = code.substring(0, code.indexOf(text)) + commentModifier.apply(text) +
                        code.substring(code.indexOf(text) + text.length());
            }
        }

        return code;
    }

    public static String capitalizeFirstChar(String string) {
        return string == null || string.isEmpty() ? "" : string.substring(0, 1).toUpperCase() + string.substring(1);
    }

    public static String patchCode(String code, List<ShaderPatch> shaderPatches) {
        for (ShaderPatch shaderPatch : shaderPatches) {
            code = shaderPatch.patch(code);
        }
        return code;
    }
}
