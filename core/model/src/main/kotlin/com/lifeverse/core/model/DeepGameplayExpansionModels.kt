package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SchoolClubType(val label: String, val primaryTrait: String) {
  DEBATE("Debate & Model UN", "Charisma & Intelligence"),
  ROBOTICS("Robotics & Coding", "Intelligence & Creativity"),
  DRAMA("Drama & Theater", "Charisma & Creativity"),
  ATHLETICS("Varsity Athletics", "Discipline & Health"),
  MUSIC("Orchestra & Band", "Creativity & Patience"),
  STUDENT_GOVT("Student Council", "Ambition & Leadership"),
  JOURNALISM("Campus Press", "Intelligence & Sociability"),
  VOLUNTEER_CORPS("Service & Ecology", "Empathy & Karma"),
}

@Serializable
data class ClubMembership(
  val clubType: SchoolClubType,
  val stage: EducationStage,
  val role: String = "Member",
  val joinedYear: Int,
  val competitionsWon: Int = 0,
  val isActive: Boolean = true,
)

@Serializable
data class ChildhoodProfile(
  val clubs: List<ClubMembership> = emptyList(),
  val teacherRapport: Int = 55,
  val academicHonors: List<String> = emptyList(),
  val schoolRivalName: String? = null,
  val childhoodBestFriendCharId: Long? = null,
)

@Serializable
data class InterviewQuestion(
  val prompt: String,
  val options: List<String>,
  val bestOptionIndex: Int,
  val statHint: String = "",
)

@Serializable
data class PendingInterviewSession(
  val professionId: String,
  val professionTitle: String,
  val employerName: String,
  val localizedAnnualSalary: Long,
  val questions: List<InterviewQuestion>,
  val currentIndex: Int = 0,
  val correctCount: Int = 0,
)

@Serializable
data class CareerWorkplaceState(
  val bossName: String = "",
  val bossRapport: Int = 55,
  val colleagueHarmony: Int = 60,
  val workplaceRivalName: String? = null,
  val annualReviewRating: Int = 3,
  val specialProjectsCompleted: Int = 0,
  val warningCount: Int = 0,
  val lastReviewSummary: String = "",
)

@Serializable
data class DeferredEventTrigger(
  val id: String,
  val triggerYear: Int,
  val eventId: String,
  val category: EventCategory,
  val title: String,
  val contextTag: String,
  val originSummary: String,
)

@Serializable
enum class LifePathType(val label: String, val subtitle: String) {
  ORDINARY("Balanced Citizen", "Build family, community, and steady independence."),
  ENTREPRENEUR("Startup Founder", "Scale private ventures across competitive sectors."),
  ACADEMIC("Scholar & Researcher", "Excel through degrees, licensing, and honors."),
  POLITICIAN("Public Statesperson", "Win offices, pass laws, and steer the treasury."),
  CRIMINAL("Underworld Operator", "Navigate heists, syndicates, trials, and survival."),
  ATHLETE("Pro Athlete", "Compete from school varsity to national stadiums."),
  CELEBRITY("Fame & Media Icon", "Grow followers, brand partnerships, and awards."),
  ARTIST("Creative Visionary", "Craft acclaimed works in film, music, or design."),
  GLOBAL_TYCOON("Global Industrialist", "Acquire estates, luxury fleets, and international ventures."),
  DYNASTY("Generational Dynasty", "Compound family prestige and enterprises across generations."),
}
