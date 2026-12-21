package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.PendingInterviewSession
import com.lifeverse.core.model.SchoolClubType
import com.lifeverse.ui.CareerSubTab
import com.lifeverse.ui.ExamResultModalState
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.theme.lifeverseColors

/** Clean callback bundle for all Career, Education, Licensing Exam, and Relocation actions. */
@Immutable
data class CareerCallbacks(
  val onSelectCareerTab: (CareerSubTab) -> Unit,
  val onPerformActivity: (ActivityDefinition) -> Unit,
  val onApplyForProfession: (String) -> Unit,
  val onWorkHarder: () -> Unit,
  val onRequestRaiseOrPromotion: () -> Unit,
  val onSwitchToFreelance: () -> Unit,
  val onResignFromJob: () -> Unit,
  val onRetireFromCareer: () -> Unit,
  val onEnrollInEducation: (String) -> Unit,
  val onStudyForExam: (String, Boolean) -> Unit,
  val onOpenExamQuiz: (ExamDefinition) -> Unit,
  val onRelocateToCountry: (String, String) -> Unit,
  val onStartJobInterview: (String) -> Unit = onApplyForProfession,
  val onPerformSpecialtyWorkAction: () -> Unit = {},
  val onInteractWorkplace: (Boolean) -> Unit = {},
  val onRunPerformanceReview: () -> Unit = {},
  val onJoinSchoolClub: (SchoolClubType) -> Unit = {},
  val onCompeteInSchoolClub: (SchoolClubType) -> Unit = {},
  val onMeetSchoolPeerOrMentor: (Boolean) -> Unit = {},
)

/**
 * Interactive exam simulation dialog stepping through [ExamDefinition.sampleQuestions]
 * with immediate explanations, plus a Fast-Track Auto-Score option.
 */
@Composable
fun ExamQuizDialog(
  exam: ExamDefinition,
  existingRecord: ExamRecord?,
  isBusy: Boolean,
  onSubmitExam: (ExamDefinition, Int?, Int?) -> Unit,
  onDismiss: () -> Unit,
) {
  val questions = exam.sampleQuestions
  val semantic = MaterialTheme.lifeverseColors
  var questionIndex by remember(exam.id) { mutableIntStateOf(0) }
  var selectedOption by remember(exam.id, questionIndex) { mutableStateOf<Int?>(null) }
  var answerLocked by remember(exam.id, questionIndex) { mutableStateOf(false) }
  var correctCount by remember(exam.id) { mutableIntStateOf(0) }

  AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          StatusBadgePill(
            text = "${exam.shortCode} • ${exam.category.label}",
            accentColor = MaterialTheme.colorScheme.primary,
          )
          StatusBadgePill(
            text = "Prep ${existingRecord?.prepLevel ?: 0}%",
            accentColor = semantic.reputation,
          )
        }
        Text(
          text = exam.name,
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (questions.isEmpty()) {
          Text(
            text = "Official licensing sitting for ${exam.shortCode}. Your current Prep Level (${existingRecord?.prepLevel ?: 0}%), Intelligence, and Discipline determine your official score.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("Passing Score: ${exam.passingScore} / ${exam.maxScore} ${exam.scoreUnit}", style = MaterialTheme.typography.labelMedium)
              Text("Unlocks: ${exam.unlocksDescription}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        } else {
          val currentQuestion = questions[questionIndex.coerceIn(0, questions.lastIndex)]
          val progress = (questionIndex + 1).toFloat() / questions.size.toFloat()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Question ${questionIndex + 1} of ${questions.size}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "Score so far: $correctCount/${questions.size}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth(),
          )

          Text(
            text = currentQuestion.prompt,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
          )

          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            currentQuestion.options.forEachIndexed { optIndex, optionText ->
              val isSelected = selectedOption == optIndex
              val isCorrectOption = optIndex == currentQuestion.correctIndex
              val borderColor = when {
                answerLocked && isCorrectOption -> semantic.health
                answerLocked && isSelected && !isCorrectOption -> MaterialTheme.colorScheme.error
                isSelected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
              }
              val bgColor = when {
                answerLocked && isCorrectOption -> semantic.health.copy(alpha = 0.12f)
                answerLocked && isSelected && !isCorrectOption -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
              }

              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable(enabled = !answerLocked && !isBusy) {
                    selectedOption = optIndex
                  },
                shape = RoundedCornerShape(12.dp),
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
              ) {
                Text(
                  text = "${('A' + optIndex)}. $optionText",
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          }

          if (answerLocked) {
            val isCorrect = selectedOption == currentQuestion.correctIndex
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = (if (isCorrect) semantic.health else MaterialTheme.colorScheme.error).copy(alpha = 0.10f),
            ) {
              Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                  text = if (isCorrect) "Correct Answer!" else "Incorrect — Review Explanation",
                  style = MaterialTheme.typography.labelMedium,
                  color = if (isCorrect) semantic.health else MaterialTheme.colorScheme.error,
                )
                Text(
                  text = currentQuestion.explanation,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      if (questions.isEmpty()) {
        Button(
          onClick = { onSubmitExam(exam, null, null) },
          enabled = !isBusy,
        ) {
          Text("Submit Official Sitting")
        }
      } else if (!answerLocked) {
        Button(
          onClick = {
            val chosen = selectedOption ?: return@Button
            if (chosen == questions[questionIndex].correctIndex) {
              correctCount += 1
            }
            answerLocked = true
          },
          enabled = selectedOption != null && !isBusy,
        ) {
          Text("Check Answer")
        }
      } else if (questionIndex < questions.lastIndex) {
        Button(
          onClick = {
            questionIndex += 1
            selectedOption = null
            answerLocked = false
          },
          enabled = !isBusy,
        ) {
          Text("Next Question")
        }
      } else {
        Button(
          onClick = { onSubmitExam(exam, correctCount, questions.size) },
          enabled = !isBusy,
        ) {
          Text("Submit Exam")
        }
      }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onDismiss, enabled = !isBusy) {
          Text("Cancel")
        }
        if (questions.isNotEmpty()) {
          OutlinedButton(
            onClick = { onSubmitExam(exam, null, null) },
            enabled = !isBusy,
          ) {
            Text("Fast-Track Auto-Score")
          }
        }
      }
    },
  )
}

/** Official exam score & percentile breakdown dialog shown right after sitting an exam. */
@Composable
fun ExamResultModal(
  state: ExamResultModalState,
  onDismiss: () -> Unit,
) {
  val exam = state.exam
  val res = state.attemptResult
  val semantic = MaterialTheme.lifeverseColors
  val maxScore = exam.maxScore.coerceAtLeast(1)
  val pct = ((res.scoreAchieved.toDouble() / maxScore.toDouble()) * 100.0).toInt().coerceIn(0, 100)
  val percentileEst = when {
    res.passed -> (50 + ((pct - ((exam.passingScore * 100) / maxScore)).coerceAtLeast(0) * 49) / 50).coerceIn(55, 99)
    else -> (pct * 48 / 100).coerceIn(5, 49)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusBadgePill(
          text = if (res.passed) "PASSED • OFFICIAL REPORT" else "DID NOT PASS • OFFICIAL REPORT",
          accentColor = if (res.passed) semantic.health else MaterialTheme.colorScheme.error,
        )
        Text(
          text = "${exam.shortCode} — ${exam.name}",
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(
            1.dp,
            if (res.passed) semantic.health.copy(alpha = 0.4f) else MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
          ),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Bottom,
            ) {
              Column {
                Text("OFFICIAL SCORE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = "${res.scoreAchieved} ${exam.scoreUnit}",
                  style = MaterialTheme.typography.headlineSmall,
                  fontWeight = FontWeight.Bold,
                  color = if (res.passed) semantic.health else MaterialTheme.colorScheme.error,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Text("EST. PERCENTILE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = "${percentileEst}th",
                  style = MaterialTheme.typography.titleLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
            StatProgressBar(
              label = "Score vs Max (${exam.maxScore} ${exam.scoreUnit})",
              value = pct,
              accentColor = if (res.passed) semantic.health else semantic.happiness,
            )
            Text(
              text = "Passing Threshold: ${exam.passingScore} ${exam.scoreUnit}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        ProfileKeyValueRow("Attempts Logged", "${res.examRecord.attempts}")
        ProfileKeyValueRow("Personal Best", "${res.examRecord.bestScore} ${exam.scoreUnit}")
        ProfileKeyValueRow("Recorded Prep Level", "${res.examRecord.prepLevel}%", showDivider = false)

        Text(
          text = res.feedbackMessage,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (res.passed) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = semantic.health.copy(alpha = 0.12f),
          ) {
            Text(
              text = "Unlocked: ${exam.unlocksDescription}",
              modifier = Modifier.padding(10.dp),
              style = MaterialTheme.typography.labelSmall,
              color = semantic.health,
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        colors = if (res.passed) {
          ButtonDefaults.buttonColors(containerColor = semantic.health)
        } else {
          ButtonDefaults.buttonColors()
        },
      ) {
        Text("Done")
      }
    },
  )
}

/** Interactive 3-question hiring interview modal for applying to eligible professions. */
@Composable
fun JobInterviewDialog(
  session: PendingInterviewSession,
  isBusy: Boolean,
  onSelectOption: (Int) -> Unit,
) {
  val question = session.questions.getOrNull(session.currentIndex) ?: return
  val progress = (session.currentIndex + 1).toFloat() / session.questions.size.coerceAtLeast(1).toFloat()
  AlertDialog(
    onDismissRequest = { /* Complete the interview questions sequentially. */ },
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusBadgePill(
          text = "Job Interview • Q${session.currentIndex + 1}/${session.questions.size}",
          accentColor = MaterialTheme.colorScheme.primary,
        )
        Text(text = session.professionTitle, style = MaterialTheme.typography.titleLarge)
        Text(
          text = session.employerName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        Text(
          text = question.prompt,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Medium,
        )
        if (question.statHint.isNotBlank()) {
          Text(
            text = question.statHint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          question.options.forEachIndexed { idx, opt ->
            OutlinedButton(
              onClick = { onSelectOption(idx) },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text(text = opt, modifier = Modifier.fillMaxWidth())
            }
          }
        }
      }
    },
    confirmButton = {},
  )
}
