package com.fufu.quiz.state

import android.content.Context
import com.fufu.quiz.importer.model.Option
import com.fufu.quiz.importer.model.Question
import com.fufu.quiz.importer.model.QuestionType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PracticeContinuityTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val preferences get() = context.getSharedPreferences("fufu_quiz_native", Context.MODE_PRIVATE)
    private val sessionKey = "practice_active_session_v1"

    @Before
    fun setUp() {
        QuizRepository.resetForTesting()
        preferences.edit().clear().commit()
        QuizRepository.init(context)
    }

    @After
    fun tearDown() {
        QuizRepository.resetForTesting()
    }

    @Test
    fun `old preferences without new keys still load and default new settings`() {
        seedBank()
        val persistedBankCount = QuizRepository.banks.size
        assertEquals(1, persistedBankCount)

        preferences.edit()
            .remove("ai_single_question_analysis_enabled")
            .remove("ai_single_question_analysis_default_migrated_v1")
            .remove("wrong_book_remembered_chapter_key")
            .remove(sessionKey)
            .commit()
        QuizRepository.resetForTesting()
        QuizRepository.init(context)

        assertEquals(persistedBankCount, QuizRepository.banks.size)
        assertEquals(2, QuizRepository.banks.first().questions.size)
        assertTrue(QuizRepository.aiSingleQuestionAnalysisEnabled)
        assertEquals(QuizRepository.WRONG_BOOK_CHAPTER_ALL_KEY, QuizRepository.rememberedWrongBookChapterKey)
        assertFalse(QuizRepository.practiceSessionRestored)
        assertTrue(QuizRepository.practiceQuestions.isEmpty())
    }

    @Test
    fun `legacy stored false single question ai setting is migrated to enabled once`() {
        preferences.edit()
            .putBoolean("ai_single_question_analysis_enabled", false)
            .remove("ai_single_question_analysis_default_migrated_v1")
            .commit()
        QuizRepository.resetForTesting()
        QuizRepository.init(context)

        assertTrue(QuizRepository.aiSingleQuestionAnalysisEnabled)
        assertTrue(preferences.getBoolean("ai_single_question_analysis_enabled", false))
        assertTrue(preferences.getBoolean("ai_single_question_analysis_default_migrated_v1", false))
    }

    @Test
    fun `explicitly disabled single question ai setting is preserved after migration`() {
        assertTrue(preferences.getBoolean("ai_single_question_analysis_default_migrated_v1", false))
        QuizRepository.setAiSingleQuestionAnalysisEnabled(context, false)
        QuizRepository.resetForTesting()
        QuizRepository.init(context)

        assertFalse(QuizRepository.aiSingleQuestionAnalysisEnabled)
        assertFalse(preferences.getBoolean("ai_single_question_analysis_enabled", true))
    }

    @Test
    fun `wrongbook chapter selection is remembered and invalid selections fall back to all`() {
        seedBank()
        QuizRepository.setRememberWrongBookStateEnabled(context, true)
        val chapterKey = QuizRepository.wrongBookChapterKey("第二章")
        QuizRepository.rememberWrongBookState(
            context = context,
            scopeKey = "all",
            chapterKey = chapterKey,
            filter = "ALL",
            sort = "RECENT_WRONG",
            types = setOf(QuestionType.SINGLE),
            reviewCountMode = "ALL",
            customCount = 10
        )
        assertEquals(chapterKey, QuizRepository.rememberedWrongBookChapterKey)

        QuizRepository.resetForTesting()
        QuizRepository.init(context)
        assertEquals(chapterKey, QuizRepository.rememberedWrongBookChapterKey)
        assertTrue(QuizRepository.rememberWrongBookStateEnabled)

        QuizRepository.rememberWrongBookState(
            context = context,
            scopeKey = "all",
            chapterKey = "chapter:不存在的章节",
            filter = "ALL",
            sort = "RECENT_WRONG",
            types = setOf(QuestionType.SINGLE),
            reviewCountMode = "ALL",
            customCount = 10
        )
        assertEquals(QuizRepository.WRONG_BOOK_CHAPTER_ALL_KEY, QuizRepository.rememberedWrongBookChapterKey)

        preferences.edit().putString("wrong_book_remembered_chapter_key", "chapter:也不存在").commit()
        QuizRepository.resetForTesting()
        QuizRepository.init(context)
        assertEquals(QuizRepository.WRONG_BOOK_CHAPTER_ALL_KEY, QuizRepository.rememberedWrongBookChapterKey)
    }

    @Test
    fun `practice index answer and submitted result survive process restart without duplicate records`() {
        seedBank()
        assertTrue(
            QuizRepository.startPracticeSession(
                questionCount = 2,
                allowedTypes = setOf(QuestionType.SINGLE, QuestionType.MULTIPLE),
                randomize = false
            )
        )
        val firstQuestion = QuizRepository.currentPracticeQuestion()!!
        assertEquals("q1", firstQuestion.id)
        QuizRepository.toggleAnswer("B", multiple = false)
        val firstResult = QuizRepository.submitPracticeQuestion()!!
        assertFalse(firstResult.correct)
        assertEquals(1, QuizRepository.wrongBook.size)
        assertEquals(0, QuizRepository.studyRecords.size)

        QuizRepository.nextQuestion()
        assertEquals(1, QuizRepository.practiceIndex)
        assertEquals("q2", QuizRepository.currentPracticeQuestion()!!.id)
        QuizRepository.toggleAnswer("A", multiple = true)
        QuizRepository.toggleAnswer("B", multiple = true)
        val firstKey = QuizRepository.practiceSessionKeyAt(0)!!
        assertEquals(listOf("A", "B"), QuizRepository.selectedAnswer)

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)

        assertTrue(QuizRepository.practiceSessionRestored)
        assertEquals(2, QuizRepository.practiceQuestions.size)
        assertEquals(1, QuizRepository.practiceIndex)
        assertEquals("q2", QuizRepository.currentPracticeQuestion()!!.id)
        assertEquals(listOf("A", "B"), QuizRepository.selectedAnswer)
        assertNotNull(QuizRepository.practiceAnswerResults[firstKey])
        assertTrue(QuizRepository.practiceAnswerResults[firstKey]!!.correct.not())
        assertNotNull(QuizRepository.practiceAnswerResults[firstKey]!!.question)
        assertEquals(1, QuizRepository.wrongBook.size)
        assertEquals(0, QuizRepository.studyRecords.size)

        QuizRepository.completePracticeSession()
        assertEquals(1, QuizRepository.studyRecords.size)
        assertTrue(QuizRepository.practiceQuestions.isEmpty())
        assertFalse(preferences.contains(sessionKey))

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)
        assertFalse(QuizRepository.practiceSessionRestored)
        assertTrue(QuizRepository.practiceQuestions.isEmpty())
        assertEquals(1, QuizRepository.studyRecords.size)
    }

    @Test
    fun `batch drafts and submitted batch state survive process restart`() {
        seedBank()
        assertTrue(
            QuizRepository.startPracticeSession(
                questionCount = 2,
                allowedTypes = setOf(QuestionType.SINGLE, QuestionType.MULTIPLE),
                randomize = false,
                practiceMode = QuizRepository.PRACTICE_MODE_BATCH,
                batchGroupSize = 2
            )
        )
        val firstKey = QuizRepository.practiceSessionKeyAt(0)!!
        val secondKey = QuizRepository.practiceSessionKeyAt(1)!!
        QuizRepository.toggleAnswer("A", multiple = false)
        QuizRepository.nextQuestion()
        QuizRepository.toggleAnswer("A", multiple = true)
        assertEquals(1, QuizRepository.practiceIndex)

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)

        assertTrue(QuizRepository.practiceSessionRestored)
        assertEquals(QuizRepository.PRACTICE_MODE_BATCH, QuizRepository.practiceMode)
        assertEquals(2, QuizRepository.practiceBatchGroupSize)
        assertEquals(1, QuizRepository.practiceIndex)
        assertEquals(listOf("A"), QuizRepository.selectedAnswer)
        assertFalse(QuizRepository.practiceBatchSubmitted)
        assertEquals(listOf("A"), QuizRepository.practiceDraftAnswers[firstKey])
        assertEquals(listOf("A"), QuizRepository.practiceDraftAnswers[secondKey])
        assertEquals(2, QuizRepository.practiceDraftAnsweredCount())
        assertEquals(0, QuizRepository.studyRecords.size)

        assertTrue(QuizRepository.submitPracticeBatch())
        assertEquals(2, QuizRepository.practiceAnswerResults.size)
        assertTrue(QuizRepository.practiceBatchSubmitted)
        assertEquals(0, QuizRepository.practiceIndex)
        assertEquals(0, QuizRepository.studyRecords.size)

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)

        assertTrue(QuizRepository.practiceSessionRestored)
        assertTrue(QuizRepository.practiceBatchSubmitted)
        assertEquals(2, QuizRepository.practiceAnswerResults.size)
        assertEquals(0, QuizRepository.practiceIndex)
        assertEquals(listOf("A"), QuizRepository.selectedAnswer)
        assertEquals(0, QuizRepository.studyRecords.size)

        QuizRepository.completePracticeSession()
        assertEquals(1, QuizRepository.studyRecords.size)
        assertFalse(preferences.contains(sessionKey))
    }

    @Test
    fun `restored sequential session advances its saved progress after completion`() {
        seedBank()
        val bankId = QuizRepository.activeBankId!!
        val allowedTypes = setOf(QuestionType.SINGLE, QuestionType.MULTIPLE)
        assertTrue(
            QuizRepository.startSequentialPracticeSession(
                questionCount = 1,
                allowedTypes = allowedTypes,
                startMode = QuizRepository.SEQUENTIAL_START_FIRST,
                practiceMode = QuizRepository.PRACTICE_MODE_INSTANT
            )
        )
        assertEquals("q1", QuizRepository.currentPracticeQuestion()!!.id)
        QuizRepository.toggleAnswer("A", multiple = false)
        assertTrue(QuizRepository.submitPracticeQuestion()!!.correct)

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)

        assertTrue(QuizRepository.practiceSessionRestored)
        assertEquals(1, QuizRepository.practiceQuestions.size)
        assertEquals("q1", QuizRepository.currentPracticeQuestion()!!.id)

        QuizRepository.completePracticeSession()
        assertEquals(1, QuizRepository.studyRecords.size)
        assertFalse(preferences.contains(sessionKey))
        assertEquals(1, QuizRepository.sequentialPracticeProgressValue("BANK:$bankId", reciteMode = false))

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)
        val bank = QuizRepository.banks.first { it.id == bankId }
        assertEquals(1, QuizRepository.sequentialPracticeProgressIndex(bank = bank, allowedTypes = allowedTypes, reciteMode = false))
        assertFalse(QuizRepository.practiceSessionRestored)
    }

    @Test
    fun `corrupt or out of range session is cleared or clamped without crashing`() {
        seedBank()
        preferences.edit().putString(sessionKey, "{not valid json").commit()
        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)
        assertFalse(QuizRepository.practiceSessionRestored)
        assertTrue(QuizRepository.practiceQuestions.isEmpty())
        assertFalse(preferences.contains(sessionKey))

        assertTrue(
            QuizRepository.startPracticeSession(
                questionCount = 2,
                allowedTypes = setOf(QuestionType.SINGLE, QuestionType.MULTIPLE),
                randomize = false
            )
        )
        val rawSession = preferences.getString(sessionKey, null)!!
        val root = JSONObject(rawSession)
        root.put("index", 99)
        root.getJSONArray("items").remove(1)
        root.remove("sessionResults")
        root.remove("answerResults")
        root.remove("drafts")
        root.put("selectedAnswer", JSONArray().put("B"))
        preferences.edit().putString(sessionKey, root.toString()).commit()

        QuizRepository.resetForTesting(clearPersistedSession = false)
        QuizRepository.init(context)

        assertTrue(QuizRepository.practiceSessionRestored)
        assertEquals(1, QuizRepository.practiceQuestions.size)
        assertEquals(0, QuizRepository.practiceIndex)
        assertEquals(QuizRepository.PRACTICE_MODE_INSTANT, QuizRepository.practiceMode)
        assertEquals(listOf("B"), QuizRepository.selectedAnswer)
        assertTrue(QuizRepository.practiceAnswerResults.isEmpty())
        assertEquals(0, QuizRepository.studyRecords.size)
    }

    private fun seedBank() {
        QuizRepository.importBank(
            context = context,
            name = "连续性测试题库",
            questions = listOf(
                Question(
                    id = "q1",
                    number = "1",
                    type = QuestionType.SINGLE,
                    question = "第一题（ ）",
                    options = listOf(Option("A", "甲"), Option("B", "乙")),
                    answer = listOf("A"),
                    analysis = "第一题解析",
                    chapter = "第一章"
                ),
                Question(
                    id = "q2",
                    number = "2",
                    type = QuestionType.MULTIPLE,
                    question = "第二题（ ）",
                    options = listOf(Option("A", "甲"), Option("B", "乙"), Option("C", "丙")),
                    answer = listOf("A", "B"),
                    analysis = "第二题解析",
                    chapter = "第二章"
                )
            )
        )
    }
}
