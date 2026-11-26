package dev.ohmyoops.ppm.app.ui.files

import dev.ohmyoops.ppm.design.RegexOperation
import dev.ohmyoops.ppm.design.RegexOperationsRequest
import dev.ohmyoops.ppm.design.SyntaxHighlighter
import dev.ohmyoops.ppm.protocol.FileSearchOptions
import dev.ohmyoops.ppm.state.files.FileSearchRegex
import dev.ohmyoops.ppm.state.files.FileSearchReplacement

/** Search uses the highlighter's existing process/isolate; it never creates a sandbox. */
internal class SearchJavascript(private val engine: SyntaxHighlighter) : FileSearchRegex {
    override suspend fun validate(options: FileSearchOptions) = engine.evaluateRegexOperations(options.request(RegexOperation.VALIDATE)).error

    override suspend fun replace(content: String, options: FileSearchOptions, replacement: String): FileSearchReplacement {
        val result = engine.evaluateRegexOperations(options.request(RegexOperation.REPLACE).copy(text = content, replacement = replacement))
        check(result.error == null) { result.error.orEmpty() }
        return FileSearchReplacement(checkNotNull(result.content) { "JavaScript replacement returned no content." }, result.count)
    }

    suspend fun highlights(text: String, options: FileSearchOptions) =
        engine.evaluateRegexOperations(options.request(RegexOperation.HIGHLIGHT).copy(texts = listOf(text))).highlights.firstOrNull().orEmpty()

    private fun FileSearchOptions.request(operation: RegexOperation) = RegexOperationsRequest(operation, query, caseSensitive, wholeWord, regex)
}
