package com.hienlh.ppm.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.hienlh.ppm.protocol.Question

/**
 * A chat's question answered somewhere else (a PPM Assistant card mirroring it): the very form the
 * chat that asked shows, with its options, "Other" where the question takes typed text, Submit and
 * Skip, answering by question id with several choices kept apart (`answersById`).
 */
@Composable
fun MirroredQuestionForm(
    questions: List<Question>,
    freeText: List<Boolean>,
    onSubmit: (Map<String, List<String>>) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QuestionCard(
        questions,
        onSubmit = {},
        onSkip = onSkip,
        modifier = modifier,
        autoFocus = false,
        freeText = freeText,
        onSubmitLists = onSubmit,
    )
}
