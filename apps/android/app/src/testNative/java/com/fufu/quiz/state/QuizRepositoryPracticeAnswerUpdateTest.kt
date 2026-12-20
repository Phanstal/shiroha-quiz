package com.fufu.quiz.state

import com.fufu.quiz.importer.model.MultiBlankSupport
import com.fufu.quiz.importer.model.Option
import com.fufu.quiz.importer.model.Question
import com.fufu.quiz.importer.model.QuestionType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizRepositoryPracticeAnswerUpdateTest {

    @After
    fun tearDown() {
        QuizRepository.resetForTesting()
    }

    @Test
    fun `replacing answer and analysis keeps current grading but refreshes result answer text`() {
        seedSingleQuestion()
        startPractice()

        QuizRepository.toggleAnswer("B", multiple = false)
        val oldResult = QuizRepository.submitPracticeQuestion()!!
        assertFalse(oldResult.correct)
        assertEquals("A", oldResult.answerText)
        assertEquals(1, QuizRepository.wrongBook.size)
        val sessionKey = QuizRepository.currentPracticeSessionKey()!!

        val updated = QuizRepository.updateCurrentPracticeQuestionAnswerAndAnalysis(
            referenceAnswer = listOf("B"),
            blankAnswers = emptyList(),
            analysis = "替换后的解析"
        )
        assertTrue(updated)

        val bankQuestion = QuizRepository.banks.single().questions.single()
        assertEquals(listOf("B"), bankQuestion.answer)
        assertEquals("替换后的解析", bankQuestion.analysis)
        assertEquals(listOf("B"), QuizRepository.wrongBook.single().question.answer)
        assertEquals("替换后的解析", QuizRepository.wrongBook.single().question.analysis)

        val storedResult = QuizRepository.practiceAnswerResults[sessionKey]!!
        assertFalse(storedResult.correct)
        assertTrue(storedResult.autoScored)
        assertEquals("B", storedResult.answerText)
        assertEquals(listOf("B"), storedResult.question.answer)
        assertEquals("替换后的解析", storedResult.question.analysis)

        val lastResult = QuizRepository.practiceLastResult!!
        assertFalse(lastResult.correct)
        assertTrue(lastResult.autoScored)
        assertEquals("B", lastResult.answerText)
        assertEquals(listOf("B"), lastResult.question.answer)

        QuizRepository.completePracticeSession()
        startPractice()
        QuizRepository.toggleAnswer("B", multiple = false)
        val newResult = QuizRepository.submitPracticeQuestion()!!
        assertTrue(newResult.correct)
        assertEquals("B", newResult.answerText)
    }

    @Test
    fun `replacing structured blank answers updates groups and preserves old grading`() {
        seedStructuredBlankQuestion()
        startPractice()

        QuizRepository.updatePracticeBlankAnswer(0, "甲")
        QuizRepository.updatePracticeBlankAnswer(1, "乙")
        val oldResult = QuizRepository.submitPracticeQuestion()!!
        assertTrue(oldResult.correct)
        assertEquals("第1空：甲\n第2空：乙", oldResult.answerText)
        val sessionKey = QuizRepository.currentPracticeSessionKey()!!

        val invalid = QuizRepository.updateCurrentPracticeQuestionAnswerAndAnalysis(
            referenceAnswer = listOf("丙；丁"),
            blankAnswers = listOf(listOf("丙"), emptyList()),
            analysis = "非法多空解析"
        )
        assertFalse(invalid)
        assertEquals("第1空：甲\n第2空：乙", MultiBlankSupport.expectedAnswerText(
            QuizRepository.banks.single().questions.single().blankAnswers
        ))

        val updated = QuizRepository.updateCurrentPracticeQuestionAnswerAndAnalysis(
            referenceAnswer = listOf("丙；丁"),
            blankAnswers = listOf(listOf("丙"), listOf("丁")),
            analysis = "替换后的多空解析"
        )
        assertTrue(updated)

        val bankQuestion = QuizRepository.banks.single().questions.single()
        assertEquals("替换后的多空解析", bankQuestion.analysis)
        assertEquals(listOf(listOf("丙"), listOf("丁")), bankQuestion.blankAnswers)
        assertEquals("第1空：丙\n第2空：丁", MultiBlankSupport.expectedAnswerText(bankQuestion.blankAnswers))

        val storedResult = QuizRepository.practiceAnswerResults[sessionKey]!!
        assertTrue(storedResult.correct)
        assertTrue(storedResult.autoScored)
        assertEquals("第1空：丙\n第2空：丁", storedResult.answerText)
        assertTrue(QuizRepository.practiceLastResult!!.correct)
        assertEquals("第1空：丙\n第2空：丁", QuizRepository.practiceLastResult!!.answerText)

        QuizRepository.completePracticeSession()
        startPractice()
        QuizRepository.updatePracticeBlankAnswer(0, "丙")
        QuizRepository.updatePracticeBlankAnswer(1, "丁")
        val newResult = QuizRepository.submitPracticeQuestion()!!
        assertTrue(newResult.correct)
        assertEquals("第1空：丙\n第2空：丁", newResult.answerText)
    }

    @Test
    fun `empty analysis or empty answer is rejected without changing the question`() {
        seedSingleQuestion()
        startPractice()

        assertFalse(
            QuizRepository.updateCurrentPracticeQuestionAnswerAndAnalysis(
                referenceAnswer = listOf("B"),
                analysis = "   "
            )
        )
        assertFalse(
            QuizRepository.updateCurrentPracticeQuestionAnswerAndAnalysis(
                referenceAnswer = emptyList(),
                analysis = "新解析"
            )
        )
        val bankQuestion = QuizRepository.banks.single().questions.single()
        assertEquals(listOf("A"), bankQuestion.answer)
        assertEquals("第一题解析", bankQuestion.analysis)
    }

    private fun startPractice() {
        assertTrue(
            QuizRepository.startPracticeSession(
                questionCount = 1,
                allowedTypes = setOf(QuestionType.SINGLE, QuestionType.BLANK),
                randomize = false
            )
        )
    }

    private fun seedSingleQuestion() {
        QuizRepository.banks.clear()
        QuizRepository.wrongBook.clear()
        QuizRepository.studyRecords.clear()
        QuizRepository.banks += QuizBank(
            id = "bank-update",
            name = "更新测试题库",
            questions = listOf(
                Question(
                    id = "q-single",
                    number = "1",
                    type = QuestionType.SINGLE,
                    question = "第一题（ ）",
                    options = listOf(Option("A", "甲"), Option("B", "乙")),
                    answer = listOf("A"),
                    analysis = "第一题解析"
                )
            )
        )
        QuizRepository.activeBankId = "bank-update"
        QuizRepository.resetExam()
    }

    private fun seedStructuredBlankQuestion() {
        QuizRepository.banks.clear()
        QuizRepository.wrongBook.clear()
        QuizRepository.studyRecords.clear()
        QuizRepository.banks += QuizBank(
            id = "bank-blank",
            name = "多空测试题库",
            questions = listOf(
                Question(
                    id = "q-blank",
                    number = "1",
                    type = QuestionType.BLANK,
                    question = "第（ ）空和第（ ）空",
                    options = emptyList(),
                    answer = listOf("甲；乙"),
                    blankAnswers = listOf(listOf("甲"), listOf("乙")),
                    analysis = "多空解析"
                )
            )
        )
        QuizRepository.activeBankId = "bank-blank"
        QuizRepository.resetExam()
    }
}
