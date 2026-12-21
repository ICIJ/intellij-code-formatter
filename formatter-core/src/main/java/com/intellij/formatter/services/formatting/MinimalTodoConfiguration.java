package com.intellij.formatter.services.formatting;

import com.intellij.ide.todo.TodoConfiguration;
import com.intellij.psi.search.TodoPattern;

/**
 * Headless {@link TodoConfiguration} for standalone formatting.
 *
 * <p>Java's {@code FormatCommentsProcessor} / {@code JDParser} queries
 * {@link TodoConfiguration#getInstance()} when formatting Javadoc comments. The default {@link TodoConfiguration}
 * constructor invokes {@code TodoAttributesUtil.createDefault()}, which requires GUI color schemes
 * ({@code EditorColorsManager}); overriding {@link #getDefaultPatterns()} avoids that dependency in headless mode.</p>
 */
public class MinimalTodoConfiguration extends TodoConfiguration {
    @Override
    protected TodoPattern[] getDefaultPatterns() {
        return new TodoPattern[0];
    }
}
