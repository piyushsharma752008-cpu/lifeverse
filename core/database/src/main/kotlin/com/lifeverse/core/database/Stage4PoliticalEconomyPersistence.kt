package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.EconomicIndicatorSnapshot
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EnterpriseEmployeeSummary
import com.lifeverse.core.model.EnterpriseFinancialRecord
import com.lifeverse.core.model.EnterpriseOwnershipRecord
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentBudget
import com.lifeverse.core.model.GovernmentDebtRecord
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.GovernmentRevenueRecord
import com.lifeverse.core.model.IndustrialProgram
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.IndustrialSectorMetric
import com.lifeverse.core.model.IndustrialZone
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.NationalizationRecord
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.PrivatizationRecord
import com.lifeverse.core.model.PublicEmployeeCompensationRecord
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicPayCommissionProposal
import com.lifeverse.core.model.PublicPrivatePartnership
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SalaryStructure
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.core.model.SubsidyPaymentRecord
import com.lifeverse.core.model.SubsidyProgram
import androidx.sqlite.execSQL

/**
 * Normalized relational persistence for all 23 Stage 4 Political Economy tables plus `governance_rules`.
 */
internal object Stage4PoliticalEconomyPersistence {

  val v3TableDdlStatements: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS governance_rules (
      country_id TEXT PRIMARY KEY NOT NULL,
      compensation_commission_independent INTEGER NOT NULL,
      commission_name TEXT NOT NULL,
      legislative_approval_for_budget INTEGER NOT NULL,
      nationalization_permitted INTEGER NOT NULL,
      nationalization_approval_label TEXT NOT NULL,
      nationalization_requires_supermajority INTEGER NOT NULL,
      privatization_approval_label TEXT NOT NULL,
      self_pay_raise_blocked INTEGER NOT NULL,
      pay_review_cycle_years INTEGER NOT NULL,
      base_consumption_tax_rate_pct REAL NOT NULL,
      base_customs_duty_rate_pct REAL NOT NULL
    )
    """.trimIndent(),
    // 1. salary_structures
    """
    CREATE TABLE IF NOT EXISTS salary_structures (
      id TEXT PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      category TEXT NOT NULL,
      grade_code TEXT NOT NULL,
      title TEXT NOT NULL,
      min_band_annual INTEGER NOT NULL,
      max_band_annual INTEGER NOT NULL,
      base_annual_salary INTEGER NOT NULL,
      allowance_pct REAL NOT NULL,
      bonus_max_pct REAL NOT NULL,
      pension_contribution_pct REAL NOT NULL,
      overtime_multiplier REAL NOT NULL,
      seniority_step_pct REAL NOT NULL,
      regional_cost_multiplier REAL NOT NULL,
      headcount INTEGER NOT NULL,
      last_reviewed_year INTEGER NOT NULL,
      requires_commission_approval INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_salary_structures_country ON salary_structures(country_id, category)",
    // 2. employee_compensation
    """
    CREATE TABLE IF NOT EXISTS employee_compensation (
      id INTEGER PRIMARY KEY NOT NULL,
      character_id INTEGER NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT NOT NULL,
      salary_structure_id TEXT NOT NULL REFERENCES salary_structures(id) ON DELETE CASCADE,
      grade_code TEXT NOT NULL,
      monthly_salary INTEGER NOT NULL,
      annual_salary INTEGER NOT NULL,
      allowances_annual INTEGER NOT NULL,
      bonuses_annual INTEGER NOT NULL,
      overtime_annual INTEGER NOT NULL,
      pension_accrued_annual INTEGER NOT NULL,
      performance_rating INTEGER NOT NULL,
      seniority_years INTEGER NOT NULL,
      effective_year INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_emp_comp_char ON employee_compensation(character_id)",
    // 3. public_pay_commissions
    """
    CREATE TABLE IF NOT EXISTS public_pay_commissions (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      proposed_by_char_id INTEGER NOT NULL,
      proposer_office_title TEXT NOT NULL,
      target_category TEXT NOT NULL,
      proposed_adjustment_pct REAL NOT NULL,
      status TEXT NOT NULL,
      commission_review_notes TEXT NOT NULL,
      fiscal_cost_annual INTEGER NOT NULL,
      proposed_year INTEGER NOT NULL,
      resolved_year INTEGER
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_pay_comm_country ON public_pay_commissions(country_id, proposed_year DESC)",
    // 4. pension_policies
    """
    CREATE TABLE IF NOT EXISTS pension_policies (
      id TEXT PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      name TEXT NOT NULL,
      eligibility_age INTEGER NOT NULL,
      replacement_rate_pct REAL NOT NULL,
      employer_contribution_pct REAL NOT NULL,
      employee_contribution_pct REAL NOT NULL,
      annual_budget_cost INTEGER NOT NULL,
      last_updated_year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 5. minimum_wage_policies
    """
    CREATE TABLE IF NOT EXISTS minimum_wage_policies (
      id TEXT PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      sector TEXT,
      label TEXT NOT NULL,
      minimum_monthly_wage INTEGER NOT NULL,
      minimum_annual_wage INTEGER NOT NULL,
      overtime_multiplier REAL NOT NULL,
      max_weekly_hours INTEGER NOT NULL,
      employer_contribution_pct REAL NOT NULL,
      mandatory_pension_pct REAL NOT NULL,
      paid_leave_days INTEGER NOT NULL,
      effective_year INTEGER NOT NULL,
      next_review_year INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_min_wage_country ON minimum_wage_policies(country_id, sector)",
    // 6. government_budgets
    """
    CREATE TABLE IF NOT EXISTS government_budgets (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      fiscal_year INTEGER NOT NULL,
      status TEXT NOT NULL,
      projected_revenue INTEGER NOT NULL,
      actual_revenue INTEGER NOT NULL,
      approved_expenditure_cap INTEGER NOT NULL,
      actual_expenditure INTEGER NOT NULL,
      surplus_or_deficit INTEGER NOT NULL,
      approved_by_legislature INTEGER NOT NULL,
      multi_year_projection_note TEXT NOT NULL,
      UNIQUE(country_id, fiscal_year)
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_gov_budget_year ON government_budgets(country_id, fiscal_year DESC)",
    // 7. budget_allocations
    """
    CREATE TABLE IF NOT EXISTS budget_allocations (
      id INTEGER PRIMARY KEY NOT NULL,
      budget_id INTEGER NOT NULL REFERENCES government_budgets(id) ON DELETE CASCADE,
      country_id TEXT NOT NULL,
      fiscal_year INTEGER NOT NULL,
      department TEXT NOT NULL,
      allocated_amount INTEGER NOT NULL,
      spent_amount INTEGER NOT NULL,
      multi_year_target_pct REAL NOT NULL,
      UNIQUE(budget_id, department)
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_budget_alloc_budget ON budget_allocations(budget_id)",
    // 8. government_revenue
    """
    CREATE TABLE IF NOT EXISTS government_revenue (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      fiscal_year INTEGER NOT NULL,
      income_tax INTEGER NOT NULL,
      corporate_tax INTEGER NOT NULL,
      consumption_tax INTEGER NOT NULL,
      customs_duties INTEGER NOT NULL,
      soe_dividends INTEGER NOT NULL,
      service_fees INTEGER NOT NULL,
      asset_sales INTEGER NOT NULL,
      total_revenue INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_gov_rev_year ON government_revenue(country_id, fiscal_year DESC)",
    // 9. government_debt
    """
    CREATE TABLE IF NOT EXISTS government_debt (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      total_public_debt INTEGER NOT NULL,
      annual_interest_rate_pct REAL NOT NULL,
      annual_debt_service INTEGER NOT NULL,
      credit_rating TEXT NOT NULL,
      bond_yield_pct REAL NOT NULL,
      deficit_this_year INTEGER NOT NULL,
      fiscal_year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 10. public_enterprises
    """
    CREATE TABLE IF NOT EXISTS public_enterprises (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      name TEXT NOT NULL,
      sector TEXT NOT NULL,
      ownership_structure TEXT NOT NULL,
      government_ownership_pct REAL NOT NULL,
      private_ownership_pct REAL NOT NULL,
      appointed_director_name TEXT NOT NULL,
      director_competence INTEGER NOT NULL,
      strategic_mandate TEXT NOT NULL,
      assets INTEGER NOT NULL,
      liabilities INTEGER NOT NULL,
      debt INTEGER NOT NULL,
      cash_reserve INTEGER NOT NULL,
      annual_revenue INTEGER NOT NULL,
      annual_costs INTEGER NOT NULL,
      annual_profit_or_loss INTEGER NOT NULL,
      workforce_count INTEGER NOT NULL,
      wage_per_employee_annual INTEGER NOT NULL,
      productivity_index REAL NOT NULL,
      production_output_index REAL NOT NULL,
      market_share_pct REAL NOT NULL,
      public_service_obligation_score INTEGER NOT NULL,
      founded_year INTEGER NOT NULL,
      status TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_soe_country ON public_enterprises(country_id, status)",
    // 11. enterprise_ownership
    """
    CREATE TABLE IF NOT EXISTS enterprise_ownership (
      id INTEGER PRIMARY KEY NOT NULL,
      enterprise_id INTEGER NOT NULL REFERENCES public_enterprises(id) ON DELETE CASCADE,
      owner_type TEXT NOT NULL,
      owner_name TEXT NOT NULL,
      ownership_pct REAL NOT NULL,
      effective_year INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_soe_ownership_ent ON enterprise_ownership(enterprise_id)",
    // 12. enterprise_financial_records
    """
    CREATE TABLE IF NOT EXISTS enterprise_financial_records (
      id INTEGER PRIMARY KEY NOT NULL,
      enterprise_id INTEGER NOT NULL REFERENCES public_enterprises(id) ON DELETE CASCADE,
      fiscal_year INTEGER NOT NULL,
      revenue INTEGER NOT NULL,
      payroll_cost INTEGER NOT NULL,
      operating_cost INTEGER NOT NULL,
      debt_service_cost INTEGER NOT NULL,
      profit_or_loss INTEGER NOT NULL,
      dividend_paid_to_treasury INTEGER NOT NULL,
      treasury_bailout_received INTEGER NOT NULL,
      assets INTEGER NOT NULL,
      liabilities INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_soe_fin_ent_year ON enterprise_financial_records(enterprise_id, fiscal_year DESC)",
    // 13. enterprise_employees
    """
    CREATE TABLE IF NOT EXISTS enterprise_employees (
      id INTEGER PRIMARY KEY NOT NULL,
      enterprise_id INTEGER NOT NULL REFERENCES public_enterprises(id) ON DELETE CASCADE,
      grade_code TEXT NOT NULL,
      role_category TEXT NOT NULL,
      headcount INTEGER NOT NULL,
      avg_annual_wage INTEGER NOT NULL
    )
    """.trimIndent(),
    // 14. industrial_programs
    """
    CREATE TABLE IF NOT EXISTS industrial_programs (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      name TEXT NOT NULL,
      focus TEXT NOT NULL,
      target_sector TEXT NOT NULL,
      total_budget INTEGER NOT NULL,
      spent_budget INTEGER NOT NULL,
      annual_allocation INTEGER NOT NULL,
      start_year INTEGER NOT NULL,
      duration_years INTEGER NOT NULL,
      lag_years INTEGER NOT NULL,
      eligible_recipients_summary TEXT NOT NULL,
      objective_summary TEXT NOT NULL,
      gdp_impact_accumulated REAL NOT NULL,
      productivity_gain_pct REAL NOT NULL,
      jobs_created INTEGER NOT NULL,
      export_boost_pct REAL NOT NULL,
      status TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_ind_prog_country ON industrial_programs(country_id, status)",
    // 15. industrial_sectors
    """
    CREATE TABLE IF NOT EXISTS industrial_sectors (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      sector_name TEXT NOT NULL,
      output_index REAL NOT NULL,
      employment_share_pct REAL NOT NULL,
      productivity_index REAL NOT NULL,
      export_competitiveness REAL NOT NULL,
      fiscal_year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 16. industrial_zones
    """
    CREATE TABLE IF NOT EXISTS industrial_zones (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      name TEXT NOT NULL,
      primary_sector TEXT NOT NULL,
      infrastructure_level INTEGER NOT NULL,
      tenant_companies_count INTEGER NOT NULL,
      employment_count INTEGER NOT NULL,
      tax_incentive_pct REAL NOT NULL,
      annual_output_value INTEGER NOT NULL,
      established_year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 17. subsidy_programs
    """
    CREATE TABLE IF NOT EXISTS subsidy_programs (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      name TEXT NOT NULL,
      category TEXT NOT NULL,
      eligibility_rule TEXT NOT NULL,
      annual_budget INTEGER NOT NULL,
      disbursed_this_year INTEGER NOT NULL,
      total_disbursed INTEGER NOT NULL,
      duration_years INTEGER NOT NULL,
      start_year INTEGER NOT NULL,
      next_review_year INTEGER NOT NULL,
      recipient_count INTEGER NOT NULL,
      outcome_score INTEGER NOT NULL,
      is_active INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_subsidy_country ON subsidy_programs(country_id, is_active)",
    // 18. subsidy_payments
    """
    CREATE TABLE IF NOT EXISTS subsidy_payments (
      id INTEGER PRIMARY KEY NOT NULL,
      program_id INTEGER NOT NULL REFERENCES subsidy_programs(id) ON DELETE CASCADE,
      country_id TEXT NOT NULL,
      recipient_type TEXT NOT NULL,
      recipient_ref_id INTEGER,
      recipient_name TEXT NOT NULL,
      amount INTEGER NOT NULL,
      fiscal_year INTEGER NOT NULL,
      outcome_note TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_subsidy_pay_prog ON subsidy_payments(program_id, fiscal_year DESC)",
    // 19. privatization_records
    """
    CREATE TABLE IF NOT EXISTS privatization_records (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      enterprise_id INTEGER NOT NULL,
      enterprise_name TEXT NOT NULL,
      transition_type TEXT NOT NULL,
      ownership_sold_pct REAL NOT NULL,
      sale_proceeds_to_treasury INTEGER NOT NULL,
      buyer_name TEXT NOT NULL,
      valuation_at_sale INTEGER NOT NULL,
      employment_impact INTEGER NOT NULL,
      approval_process TEXT NOT NULL,
      year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 20. nationalization_records
    """
    CREATE TABLE IF NOT EXISTS nationalization_records (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      target_business_id INTEGER,
      target_name TEXT NOT NULL,
      sector TEXT NOT NULL,
      compensation_paid INTEGER NOT NULL,
      assumed_debt INTEGER NOT NULL,
      legal_authority TEXT NOT NULL,
      legislature_vote_margin TEXT NOT NULL,
      public_approval_delta INTEGER NOT NULL,
      year INTEGER NOT NULL
    )
    """.trimIndent(),
    // 21. public_private_partnerships
    """
    CREATE TABLE IF NOT EXISTS public_private_partnerships (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      region_id TEXT,
      name TEXT NOT NULL,
      sector TEXT NOT NULL,
      private_partner_name TEXT NOT NULL,
      public_contribution INTEGER NOT NULL,
      private_contribution INTEGER NOT NULL,
      revenue_share_public_pct REAL NOT NULL,
      duration_years INTEGER NOT NULL,
      start_year INTEGER NOT NULL,
      service_quality_index INTEGER NOT NULL,
      annual_public_return INTEGER NOT NULL,
      status TEXT NOT NULL
    )
    """.trimIndent(),
    // 22. economic_policy_history
    """
    CREATE TABLE IF NOT EXISTS economic_policy_history (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      year INTEGER NOT NULL,
      policy_area TEXT NOT NULL,
      title TEXT NOT NULL,
      actor_name TEXT NOT NULL,
      actor_office_title TEXT NOT NULL,
      summary TEXT NOT NULL,
      fiscal_impact INTEGER NOT NULL,
      approval_impact INTEGER NOT NULL,
      outcome_status TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_econ_history_country_year ON economic_policy_history(country_id, year DESC)",
    // 23. economic_indicators
    """
    CREATE TABLE IF NOT EXISTS economic_indicators (
      id INTEGER PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL,
      fiscal_year INTEGER NOT NULL,
      employment_rate_pct REAL NOT NULL,
      unemployment_rate_pct REAL NOT NULL,
      avg_household_income INTEGER NOT NULL,
      consumption_index REAL NOT NULL,
      productivity_index REAL NOT NULL,
      inflation_pct REAL NOT NULL,
      gdp_growth_pct REAL NOT NULL,
      tax_revenue INTEGER NOT NULL,
      gov_expenditure INTEGER NOT NULL,
      public_debt INTEGER NOT NULL,
      business_profitability_index REAL NOT NULL,
      competition_index REAL NOT NULL,
      regional_disparity_index REAL NOT NULL,
      public_approval INTEGER NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_econ_ind_country_year ON economic_indicators(country_id, fiscal_year DESC)",
  )

  fun syncStage4Tables(conn: SQLiteConnection, snapshot: GameSnapshot) {
    // Delete parent-dependent child tables first, then parents, then re-insert cleanly
    conn.execSQL("DELETE FROM employee_compensation")
    conn.execSQL("DELETE FROM budget_allocations")
    conn.execSQL("DELETE FROM enterprise_ownership")
    conn.execSQL("DELETE FROM enterprise_financial_records")
    conn.execSQL("DELETE FROM enterprise_employees")
    conn.execSQL("DELETE FROM subsidy_payments")

    replaceRows(conn, "governance_rules", UPSERT_GOVERNANCE_RULE_SQL, snapshot.governanceRules) { r ->
      bindText(1, r.countryId)
      bindBooleanInt(2, r.compensationCommissionIndependent)
      bindText(3, r.commissionName)
      bindBooleanInt(4, r.legislativeApprovalForBudget)
      bindBooleanInt(5, r.nationalizationPermitted)
      bindText(6, r.nationalizationApprovalLabel)
      bindBooleanInt(7, r.nationalizationRequiresSupermajority)
      bindText(8, r.privatizationApprovalLabel)
      bindBooleanInt(9, r.selfPayRaiseBlocked)
      bindInt(10, r.payReviewCycleYears)
      bindDouble(11, r.baseConsumptionTaxRatePct)
      bindDouble(12, r.baseCustomsDutyRatePct)
    }

    replaceRows(conn, "salary_structures", UPSERT_SALARY_STRUCTURE_SQL, snapshot.salaryStructures) { s ->
      bindText(1, s.id)
      bindText(2, s.countryId)
      bindText(3, s.category.name)
      bindText(4, s.gradeCode)
      bindText(5, s.title)
      bindLong(6, s.minBandAnnual)
      bindLong(7, s.maxBandAnnual)
      bindLong(8, s.baseAnnualSalary)
      bindDouble(9, s.allowancePct)
      bindDouble(10, s.bonusMaxPct)
      bindDouble(11, s.pensionContributionPct)
      bindDouble(12, s.overtimeMultiplier)
      bindDouble(13, s.seniorityStepPct)
      bindDouble(14, s.regionalCostMultiplier)
      bindInt(15, s.headcount)
      bindInt(16, s.lastReviewedYear)
      bindBooleanInt(17, s.requiresCommissionApproval)
    }

    conn.executeBatch(UPSERT_EMP_COMP_SQL, snapshot.publicCompensationRecords) { c ->
      bindLong(1, c.id)
      bindLong(2, c.characterId)
      bindText(3, c.countryId)
      bindText(4, c.regionId)
      bindText(5, c.salaryStructureId)
      bindText(6, c.gradeCode)
      bindLong(7, c.monthlySalary)
      bindLong(8, c.annualSalary)
      bindLong(9, c.allowancesAnnual)
      bindLong(10, c.bonusesAnnual)
      bindLong(11, c.overtimeAnnual)
      bindLong(12, c.pensionAccruedAnnual)
      bindInt(13, c.performanceRating)
      bindInt(14, c.seniorityYears)
      bindInt(15, c.effectiveYear)
    }

    replaceRows(conn, "public_pay_commissions", UPSERT_PAY_COMM_SQL, snapshot.payCommissionProposals) { p ->
      bindLong(1, p.id)
      bindText(2, p.countryId)
      bindLong(3, p.proposedByCharId)
      bindText(4, p.proposerOfficeTitle)
      bindText(5, p.targetCategory.name)
      bindDouble(6, p.proposedAdjustmentPct)
      bindText(7, p.status)
      bindText(8, p.commissionReviewNotes)
      bindLong(9, p.fiscalCostAnnual)
      bindInt(10, p.proposedYear)
      bindNullableInt(11, p.resolvedYear)
    }

    replaceRows(conn, "pension_policies", UPSERT_PENSION_SQL, snapshot.pensionPolicies) { p ->
      bindText(1, p.id)
      bindText(2, p.countryId)
      bindText(3, p.name)
      bindInt(4, p.eligibilityAge)
      bindDouble(5, p.replacementRatePct)
      bindDouble(6, p.employerContributionPct)
      bindDouble(7, p.employeeContributionPct)
      bindLong(8, p.annualBudgetCost)
      bindInt(9, p.lastUpdatedYear)
    }

    replaceRows(conn, "minimum_wage_policies", UPSERT_MIN_WAGE_SQL, snapshot.minimumWagePolicies) { w ->
      bindText(1, w.id)
      bindText(2, w.countryId)
      bindNullableText(3, w.regionId)
      bindNullableText(4, w.sector)
      bindText(5, w.label)
      bindLong(6, w.minimumMonthlyWage)
      bindLong(7, w.minimumAnnualWage)
      bindDouble(8, w.overtimeMultiplier)
      bindInt(9, w.maxWeeklyHours)
      bindDouble(10, w.employerContributionPct)
      bindDouble(11, w.mandatoryPensionPct)
      bindInt(12, w.paidLeaveDays)
      bindInt(13, w.effectiveYear)
      bindInt(14, w.nextReviewYear)
    }

    replaceRows(conn, "government_budgets", UPSERT_BUDGET_SQL, snapshot.governmentBudgets) { b ->
      bindLong(1, b.id)
      bindText(2, b.countryId)
      bindInt(3, b.fiscalYear)
      bindText(4, b.status)
      bindLong(5, b.projectedRevenue)
      bindLong(6, b.actualRevenue)
      bindLong(7, b.approvedExpenditureCap)
      bindLong(8, b.actualExpenditure)
      bindLong(9, b.surplusOrDeficit)
      bindBooleanInt(10, b.approvedByLegislature)
      bindText(11, b.multiYearProjectionNote)
    }

    conn.executeBatch(UPSERT_BUDGET_ALLOC_SQL, snapshot.budgetAllocations) { a ->
      bindLong(1, a.id)
      bindLong(2, a.budgetId)
      bindText(3, a.countryId)
      bindInt(4, a.fiscalYear)
      bindText(5, a.department.name)
      bindLong(6, a.allocatedAmount)
      bindLong(7, a.spentAmount)
      bindDouble(8, a.multiYearTargetPct)
    }

    replaceRows(conn, "government_revenue", UPSERT_GOV_REV_SQL, snapshot.governmentRevenues) { r ->
      bindLong(1, r.id)
      bindText(2, r.countryId)
      bindInt(3, r.fiscalYear)
      bindLong(4, r.incomeTax)
      bindLong(5, r.corporateTax)
      bindLong(6, r.consumptionTax)
      bindLong(7, r.customsDuties)
      bindLong(8, r.soeDividends)
      bindLong(9, r.serviceFees)
      bindLong(10, r.assetSales)
      bindLong(11, r.totalRevenue)
    }

    val debts = listOfNotNull(snapshot.governmentDebt)
    replaceRows(conn, "government_debt", UPSERT_GOV_DEBT_SQL, debts) { d ->
      bindLong(1, d.id)
      bindText(2, d.countryId)
      bindLong(3, d.totalPublicDebt)
      bindDouble(4, d.annualInterestRatePct)
      bindLong(5, d.annualDebtService)
      bindText(6, d.creditRating)
      bindDouble(7, d.bondYieldPct)
      bindLong(8, d.deficitThisYear)
      bindInt(9, d.fiscalYear)
    }

    replaceRows(conn, "public_enterprises", UPSERT_SOE_SQL, snapshot.publicEnterprises) { e ->
      bindLong(1, e.id)
      bindText(2, e.countryId)
      bindNullableText(3, e.regionId)
      bindText(4, e.name)
      bindText(5, e.sector.name)
      bindText(6, e.ownershipStructure.name)
      bindDouble(7, e.governmentOwnershipPct)
      bindDouble(8, e.privateOwnershipPct)
      bindText(9, e.appointedDirectorName)
      bindInt(10, e.directorCompetence)
      bindText(11, e.strategicMandate)
      bindLong(12, e.assets)
      bindLong(13, e.liabilities)
      bindLong(14, e.debt)
      bindLong(15, e.cashReserve)
      bindLong(16, e.annualRevenue)
      bindLong(17, e.annualCosts)
      bindLong(18, e.annualProfitOrLoss)
      bindInt(19, e.workforceCount)
      bindLong(20, e.wagePerEmployeeAnnual)
      bindDouble(21, e.productivityIndex)
      bindDouble(22, e.productionOutputIndex)
      bindDouble(23, e.marketSharePct)
      bindInt(24, e.publicServiceObligationScore)
      bindInt(25, e.foundedYear)
      bindText(26, e.status)
    }

    conn.executeBatch(UPSERT_SOE_OWN_SQL, snapshot.enterpriseOwnerships) { o ->
      bindLong(1, o.id)
      bindLong(2, o.enterpriseId)
      bindText(3, o.ownerType)
      bindText(4, o.ownerName)
      bindDouble(5, o.ownershipPct)
      bindInt(6, o.effectiveYear)
    }

    conn.executeBatch(UPSERT_SOE_FIN_SQL, snapshot.enterpriseFinancials) { f ->
      bindLong(1, f.id)
      bindLong(2, f.enterpriseId)
      bindInt(3, f.fiscalYear)
      bindLong(4, f.revenue)
      bindLong(5, f.payrollCost)
      bindLong(6, f.operatingCost)
      bindLong(7, f.debtServiceCost)
      bindLong(8, f.profitOrLoss)
      bindLong(9, f.dividendPaidToTreasury)
      bindLong(10, f.treasuryBailoutReceived)
      bindLong(11, f.assets)
      bindLong(12, f.liabilities)
    }

    conn.executeBatch(UPSERT_SOE_EMP_SQL, snapshot.enterpriseEmployees) { emp ->
      bindLong(1, emp.id)
      bindLong(2, emp.enterpriseId)
      bindText(3, emp.gradeCode)
      bindText(4, emp.roleCategory.name)
      bindInt(5, emp.headcount)
      bindLong(6, emp.avgAnnualWage)
    }

    replaceRows(conn, "industrial_programs", UPSERT_IND_PROG_SQL, snapshot.industrialPrograms) { p ->
      bindLong(1, p.id)
      bindText(2, p.countryId)
      bindNullableText(3, p.regionId)
      bindText(4, p.name)
      bindText(5, p.focus.name)
      bindText(6, p.targetSector)
      bindLong(7, p.totalBudget)
      bindLong(8, p.spentBudget)
      bindLong(9, p.annualAllocation)
      bindInt(10, p.startYear)
      bindInt(11, p.durationYears)
      bindInt(12, p.lagYears)
      bindText(13, p.eligibleRecipientsSummary)
      bindText(14, p.objectiveSummary)
      bindDouble(15, p.gdpImpactAccumulated)
      bindDouble(16, p.productivityGainPct)
      bindInt(17, p.jobsCreated)
      bindDouble(18, p.exportBoostPct)
      bindText(19, p.status)
    }

    replaceRows(conn, "industrial_sectors", UPSERT_IND_SEC_SQL, snapshot.industrialSectors) { s ->
      bindLong(1, s.id)
      bindText(2, s.countryId)
      bindText(3, s.sectorName)
      bindDouble(4, s.outputIndex)
      bindDouble(5, s.employmentSharePct)
      bindDouble(6, s.productivityIndex)
      bindDouble(7, s.exportCompetitiveness)
      bindInt(8, s.fiscalYear)
    }

    replaceRows(conn, "industrial_zones", UPSERT_IND_ZONE_SQL, snapshot.industrialZones) { z ->
      bindLong(1, z.id)
      bindText(2, z.countryId)
      bindNullableText(3, z.regionId)
      bindText(4, z.name)
      bindText(5, z.primarySector)
      bindInt(6, z.infrastructureLevel)
      bindInt(7, z.tenantCompaniesCount)
      bindInt(8, z.employmentCount)
      bindDouble(9, z.taxIncentivePct)
      bindLong(10, z.annualOutputValue)
      bindInt(11, z.establishedYear)
    }

    replaceRows(conn, "subsidy_programs", UPSERT_SUBSIDY_PROG_SQL, snapshot.subsidyPrograms) { sp ->
      bindLong(1, sp.id)
      bindText(2, sp.countryId)
      bindNullableText(3, sp.regionId)
      bindText(4, sp.name)
      bindText(5, sp.category.name)
      bindText(6, sp.eligibilityRule)
      bindLong(7, sp.annualBudget)
      bindLong(8, sp.disbursedThisYear)
      bindLong(9, sp.totalDisbursed)
      bindInt(10, sp.durationYears)
      bindInt(11, sp.startYear)
      bindInt(12, sp.nextReviewYear)
      bindInt(13, sp.recipientCount)
      bindInt(14, sp.outcomeScore)
      bindBooleanInt(15, sp.isActive)
    }

    conn.executeBatch(UPSERT_SUBSIDY_PAY_SQL, snapshot.subsidyPayments) { pay ->
      bindLong(1, pay.id)
      bindLong(2, pay.programId)
      bindText(3, pay.countryId)
      bindText(4, pay.recipientType)
      bindNullableLong(5, pay.recipientRefId)
      bindText(6, pay.recipientName)
      bindLong(7, pay.amount)
      bindInt(8, pay.fiscalYear)
      bindText(9, pay.outcomeNote)
    }

    replaceRows(conn, "privatization_records", UPSERT_PRIVATIZATION_SQL, snapshot.privatizationRecords) { pr ->
      bindLong(1, pr.id)
      bindText(2, pr.countryId)
      bindLong(3, pr.enterpriseId)
      bindText(4, pr.enterpriseName)
      bindText(5, pr.transitionType.name)
      bindDouble(6, pr.ownershipSoldPct)
      bindLong(7, pr.saleProceedsToTreasury)
      bindText(8, pr.buyerName)
      bindLong(9, pr.valuationAtSale)
      bindInt(10, pr.employmentImpact)
      bindText(11, pr.approvalProcess)
      bindInt(12, pr.year)
    }

    replaceRows(conn, "nationalization_records", UPSERT_NATIONALIZATION_SQL, snapshot.nationalizationRecords) { nr ->
      bindLong(1, nr.id)
      bindText(2, nr.countryId)
      bindNullableLong(3, nr.targetBusinessId)
      bindText(4, nr.targetName)
      bindText(5, nr.sector)
      bindLong(6, nr.compensationPaid)
      bindLong(7, nr.assumedDebt)
      bindText(8, nr.legalAuthority)
      bindText(9, nr.legislatureVoteMargin)
      bindInt(10, nr.publicApprovalDelta)
      bindInt(11, nr.year)
    }

    replaceRows(conn, "public_private_partnerships", UPSERT_PPP_SQL, snapshot.ppps) { ppp ->
      bindLong(1, ppp.id)
      bindText(2, ppp.countryId)
      bindNullableText(3, ppp.regionId)
      bindText(4, ppp.name)
      bindText(5, ppp.sector.name)
      bindText(6, ppp.privatePartnerName)
      bindLong(7, ppp.publicContribution)
      bindLong(8, ppp.privateContribution)
      bindDouble(9, ppp.revenueSharePublicPct)
      bindInt(10, ppp.durationYears)
      bindInt(11, ppp.startYear)
      bindInt(12, ppp.serviceQualityIndex)
      bindLong(13, ppp.annualPublicReturn)
      bindText(14, ppp.status)
    }

    replaceRows(conn, "economic_policy_history", UPSERT_ECON_HISTORY_SQL, snapshot.economicPolicyHistory) { h ->
      bindLong(1, h.id)
      bindText(2, h.countryId)
      bindInt(3, h.year)
      bindText(4, h.policyArea)
      bindText(5, h.title)
      bindText(6, h.actorName)
      bindText(7, h.actorOfficeTitle)
      bindText(8, h.summary)
      bindLong(9, h.fiscalImpact)
      bindInt(10, h.approvalImpact)
      bindText(11, h.outcomeStatus)
    }

    replaceRows(conn, "economic_indicators", UPSERT_ECON_INDICATOR_SQL, snapshot.economicIndicators) { ind ->
      bindLong(1, ind.id)
      bindText(2, ind.countryId)
      bindInt(3, ind.fiscalYear)
      bindDouble(4, ind.employmentRatePct)
      bindDouble(5, ind.unemploymentRatePct)
      bindLong(6, ind.avgHouseholdIncome)
      bindDouble(7, ind.consumptionIndex)
      bindDouble(8, ind.productivityIndex)
      bindDouble(9, ind.inflationPct)
      bindDouble(10, ind.gdpGrowthPct)
      bindLong(11, ind.taxRevenue)
      bindLong(12, ind.govExpenditure)
      bindLong(13, ind.publicDebt)
      bindDouble(14, ind.businessProfitabilityIndex)
      bindDouble(15, ind.competitionIndex)
      bindDouble(16, ind.regionalDisparityIndex)
      bindInt(17, ind.publicApproval)
    }
  }

  data class Stage4LoadedData(
    val governanceRules: List<GovernmentGovernanceRule>,
    val salaryStructures: List<SalaryStructure>,
    val publicCompensationRecords: List<PublicEmployeeCompensationRecord>,
    val payCommissionProposals: List<PublicPayCommissionProposal>,
    val pensionPolicies: List<PensionPolicy>,
    val minimumWagePolicies: List<MinimumWagePolicy>,
    val governmentBudgets: List<GovernmentBudget>,
    val budgetAllocations: List<BudgetAllocation>,
    val governmentRevenues: List<GovernmentRevenueRecord>,
    val governmentDebt: GovernmentDebtRecord?,
    val publicEnterprises: List<PublicEnterprise>,
    val enterpriseOwnerships: List<EnterpriseOwnershipRecord>,
    val enterpriseFinancials: List<EnterpriseFinancialRecord>,
    val enterpriseEmployees: List<EnterpriseEmployeeSummary>,
    val industrialPrograms: List<IndustrialProgram>,
    val industrialSectors: List<IndustrialSectorMetric>,
    val industrialZones: List<IndustrialZone>,
    val subsidyPrograms: List<SubsidyProgram>,
    val subsidyPayments: List<SubsidyPaymentRecord>,
    val ppps: List<PublicPrivatePartnership>,
    val privatizationRecords: List<PrivatizationRecord>,
    val nationalizationRecords: List<NationalizationRecord>,
    val economicPolicyHistory: List<EconomicPolicyHistoryEntry>,
    val economicIndicators: List<EconomicIndicatorSnapshot>,
  )

  fun readStage4Data(conn: SQLiteConnection): Stage4LoadedData {
    val governanceRules = conn.queryList(SELECT_GOVERNANCE_RULES_SQL) { stmt ->
      GovernmentGovernanceRule(
        countryId = stmt.getText(0),
        compensationCommissionIndependent = stmt.getBooleanInt(1),
        commissionName = stmt.getText(2),
        legislativeApprovalForBudget = stmt.getBooleanInt(3),
        nationalizationPermitted = stmt.getBooleanInt(4),
        nationalizationApprovalLabel = stmt.getText(5),
        nationalizationRequiresSupermajority = stmt.getBooleanInt(6),
        privatizationApprovalLabel = stmt.getText(7),
        selfPayRaiseBlocked = stmt.getBooleanInt(8),
        payReviewCycleYears = stmt.getInt(9),
        baseConsumptionTaxRatePct = stmt.getDouble(10),
        baseCustomsDutyRatePct = stmt.getDouble(11),
      )
    }

    val salaryStructures = conn.queryList(SELECT_SALARY_STRUCTURES_SQL) { stmt ->
      SalaryStructure(
        id = stmt.getText(0),
        countryId = stmt.getText(1),
        category = stmt.getEnum(2, PublicServiceCategory.CIVIL_SERVANTS),
        gradeCode = stmt.getText(3),
        title = stmt.getText(4),
        minBandAnnual = stmt.getLong(5),
        maxBandAnnual = stmt.getLong(6),
        baseAnnualSalary = stmt.getLong(7),
        allowancePct = stmt.getDouble(8),
        bonusMaxPct = stmt.getDouble(9),
        pensionContributionPct = stmt.getDouble(10),
        overtimeMultiplier = stmt.getDouble(11),
        seniorityStepPct = stmt.getDouble(12),
        regionalCostMultiplier = stmt.getDouble(13),
        headcount = stmt.getInt(14),
        lastReviewedYear = stmt.getInt(15),
        requiresCommissionApproval = stmt.getBooleanInt(16),
      )
    }

    val publicCompensationRecords = conn.queryList(SELECT_EMP_COMP_SQL) { stmt ->
      PublicEmployeeCompensationRecord(
        id = stmt.getLong(0),
        characterId = stmt.getLong(1),
        countryId = stmt.getText(2),
        regionId = stmt.getText(3),
        salaryStructureId = stmt.getText(4),
        gradeCode = stmt.getText(5),
        monthlySalary = stmt.getLong(6),
        annualSalary = stmt.getLong(7),
        allowancesAnnual = stmt.getLong(8),
        bonusesAnnual = stmt.getLong(9),
        overtimeAnnual = stmt.getLong(10),
        pensionAccruedAnnual = stmt.getLong(11),
        performanceRating = stmt.getInt(12),
        seniorityYears = stmt.getInt(13),
        effectiveYear = stmt.getInt(14),
      )
    }

    val payCommissionProposals = conn.queryList(SELECT_PAY_COMM_SQL) { stmt ->
      PublicPayCommissionProposal(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        proposedByCharId = stmt.getLong(2),
        proposerOfficeTitle = stmt.getText(3),
        targetCategory = stmt.getEnum(4, PublicServiceCategory.CIVIL_SERVANTS),
        proposedAdjustmentPct = stmt.getDouble(5),
        status = stmt.getText(6),
        commissionReviewNotes = stmt.getText(7),
        fiscalCostAnnual = stmt.getLong(8),
        proposedYear = stmt.getInt(9),
        resolvedYear = stmt.getNullableInt(10),
      )
    }

    val pensionPolicies = conn.queryList(SELECT_PENSION_SQL) { stmt ->
      PensionPolicy(
        id = stmt.getText(0),
        countryId = stmt.getText(1),
        name = stmt.getText(2),
        eligibilityAge = stmt.getInt(3),
        replacementRatePct = stmt.getDouble(4),
        employerContributionPct = stmt.getDouble(5),
        employeeContributionPct = stmt.getDouble(6),
        annualBudgetCost = stmt.getLong(7),
        lastUpdatedYear = stmt.getInt(8),
      )
    }

    val minimumWagePolicies = conn.queryList(SELECT_MIN_WAGE_SQL) { stmt ->
      MinimumWagePolicy(
        id = stmt.getText(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        sector = stmt.getNullableText(3),
        label = stmt.getText(4),
        minimumMonthlyWage = stmt.getLong(5),
        minimumAnnualWage = stmt.getLong(6),
        overtimeMultiplier = stmt.getDouble(7),
        maxWeeklyHours = stmt.getInt(8),
        employerContributionPct = stmt.getDouble(9),
        mandatoryPensionPct = stmt.getDouble(10),
        paidLeaveDays = stmt.getInt(11),
        effectiveYear = stmt.getInt(12),
        nextReviewYear = stmt.getInt(13),
      )
    }

    val governmentBudgets = conn.queryList(SELECT_BUDGET_SQL) { stmt ->
      GovernmentBudget(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        fiscalYear = stmt.getInt(2),
        status = stmt.getText(3),
        projectedRevenue = stmt.getLong(4),
        actualRevenue = stmt.getLong(5),
        approvedExpenditureCap = stmt.getLong(6),
        actualExpenditure = stmt.getLong(7),
        surplusOrDeficit = stmt.getLong(8),
        approvedByLegislature = stmt.getBooleanInt(9),
        multiYearProjectionNote = stmt.getText(10),
      )
    }

    val budgetAllocations = conn.queryList(SELECT_BUDGET_ALLOC_SQL) { stmt ->
      BudgetAllocation(
        id = stmt.getLong(0),
        budgetId = stmt.getLong(1),
        countryId = stmt.getText(2),
        fiscalYear = stmt.getInt(3),
        department = stmt.getEnum(4, BudgetDepartment.PUBLIC_PAYROLL),
        allocatedAmount = stmt.getLong(5),
        spentAmount = stmt.getLong(6),
        multiYearTargetPct = stmt.getDouble(7),
      )
    }

    val governmentRevenues = conn.queryList(SELECT_GOV_REV_SQL) { stmt ->
      GovernmentRevenueRecord(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        fiscalYear = stmt.getInt(2),
        incomeTax = stmt.getLong(3),
        corporateTax = stmt.getLong(4),
        consumptionTax = stmt.getLong(5),
        customsDuties = stmt.getLong(6),
        soeDividends = stmt.getLong(7),
        serviceFees = stmt.getLong(8),
        assetSales = stmt.getLong(9),
        totalRevenue = stmt.getLong(10),
      )
    }

    val governmentDebt = conn.queryFirstOrNull(SELECT_GOV_DEBT_SQL) { stmt ->
      GovernmentDebtRecord(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        totalPublicDebt = stmt.getLong(2),
        annualInterestRatePct = stmt.getDouble(3),
        annualDebtService = stmt.getLong(4),
        creditRating = stmt.getText(5),
        bondYieldPct = stmt.getDouble(6),
        deficitThisYear = stmt.getLong(7),
        fiscalYear = stmt.getInt(8),
      )
    }

    val publicEnterprises = conn.queryList(SELECT_SOE_SQL) { stmt ->
      PublicEnterprise(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        name = stmt.getText(3),
        sector = stmt.getEnum(4, PublicEnterpriseSector.ENERGY),
        ownershipStructure = stmt.getEnum(5, PublicOwnershipStructure.FULL_STATE),
        governmentOwnershipPct = stmt.getDouble(6),
        privateOwnershipPct = stmt.getDouble(7),
        appointedDirectorName = stmt.getText(8),
        directorCompetence = stmt.getInt(9),
        strategicMandate = stmt.getText(10),
        assets = stmt.getLong(11),
        liabilities = stmt.getLong(12),
        debt = stmt.getLong(13),
        cashReserve = stmt.getLong(14),
        annualRevenue = stmt.getLong(15),
        annualCosts = stmt.getLong(16),
        annualProfitOrLoss = stmt.getLong(17),
        workforceCount = stmt.getInt(18),
        wagePerEmployeeAnnual = stmt.getLong(19),
        productivityIndex = stmt.getDouble(20),
        productionOutputIndex = stmt.getDouble(21),
        marketSharePct = stmt.getDouble(22),
        publicServiceObligationScore = stmt.getInt(23),
        foundedYear = stmt.getInt(24),
        status = stmt.getText(25),
      )
    }

    val enterpriseOwnerships = conn.queryList(SELECT_SOE_OWN_SQL) { stmt ->
      EnterpriseOwnershipRecord(
        id = stmt.getLong(0),
        enterpriseId = stmt.getLong(1),
        ownerType = stmt.getText(2),
        ownerName = stmt.getText(3),
        ownershipPct = stmt.getDouble(4),
        effectiveYear = stmt.getInt(5),
      )
    }

    val enterpriseFinancials = conn.queryList(SELECT_SOE_FIN_SQL) { stmt ->
      EnterpriseFinancialRecord(
        id = stmt.getLong(0),
        enterpriseId = stmt.getLong(1),
        fiscalYear = stmt.getInt(2),
        revenue = stmt.getLong(3),
        payrollCost = stmt.getLong(4),
        operatingCost = stmt.getLong(5),
        debtServiceCost = stmt.getLong(6),
        profitOrLoss = stmt.getLong(7),
        dividendPaidToTreasury = stmt.getLong(8),
        treasuryBailoutReceived = stmt.getLong(9),
        assets = stmt.getLong(10),
        liabilities = stmt.getLong(11),
      )
    }

    val enterpriseEmployees = conn.queryList(SELECT_SOE_EMP_SQL) { stmt ->
      EnterpriseEmployeeSummary(
        id = stmt.getLong(0),
        enterpriseId = stmt.getLong(1),
        gradeCode = stmt.getText(2),
        roleCategory = stmt.getEnum(3, PublicServiceCategory.SOE_EMPLOYEES),
        headcount = stmt.getInt(4),
        avgAnnualWage = stmt.getLong(5),
      )
    }

    val industrialPrograms = conn.queryList(SELECT_IND_PROG_SQL) { stmt ->
      IndustrialProgram(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        name = stmt.getText(3),
        focus = stmt.getEnum(4, IndustrialProgramFocus.INDUSTRIAL_ZONE),
        targetSector = stmt.getText(5),
        totalBudget = stmt.getLong(6),
        spentBudget = stmt.getLong(7),
        annualAllocation = stmt.getLong(8),
        startYear = stmt.getInt(9),
        durationYears = stmt.getInt(10),
        lagYears = stmt.getInt(11),
        eligibleRecipientsSummary = stmt.getText(12),
        objectiveSummary = stmt.getText(13),
        gdpImpactAccumulated = stmt.getDouble(14),
        productivityGainPct = stmt.getDouble(15),
        jobsCreated = stmt.getInt(16),
        exportBoostPct = stmt.getDouble(17),
        status = stmt.getText(18),
      )
    }

    val industrialSectors = conn.queryList(SELECT_IND_SEC_SQL) { stmt ->
      IndustrialSectorMetric(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        sectorName = stmt.getText(2),
        outputIndex = stmt.getDouble(3),
        employmentSharePct = stmt.getDouble(4),
        productivityIndex = stmt.getDouble(5),
        exportCompetitiveness = stmt.getDouble(6),
        fiscalYear = stmt.getInt(7),
      )
    }

    val industrialZones = conn.queryList(SELECT_IND_ZONE_SQL) { stmt ->
      IndustrialZone(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        name = stmt.getText(3),
        primarySector = stmt.getText(4),
        infrastructureLevel = stmt.getInt(5),
        tenantCompaniesCount = stmt.getInt(6),
        employmentCount = stmt.getInt(7),
        taxIncentivePct = stmt.getDouble(8),
        annualOutputValue = stmt.getLong(9),
        establishedYear = stmt.getInt(10),
      )
    }

    val subsidyPrograms = conn.queryList(SELECT_SUBSIDY_PROG_SQL) { stmt ->
      SubsidyProgram(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        name = stmt.getText(3),
        category = stmt.getEnum(4, SubsidyCategory.SMALL_BUSINESS_GRANTS),
        eligibilityRule = stmt.getText(5),
        annualBudget = stmt.getLong(6),
        disbursedThisYear = stmt.getLong(7),
        totalDisbursed = stmt.getLong(8),
        durationYears = stmt.getInt(9),
        startYear = stmt.getInt(10),
        nextReviewYear = stmt.getInt(11),
        recipientCount = stmt.getInt(12),
        outcomeScore = stmt.getInt(13),
        isActive = stmt.getBooleanInt(14),
      )
    }

    val subsidyPayments = conn.queryList(SELECT_SUBSIDY_PAY_SQL) { stmt ->
      SubsidyPaymentRecord(
        id = stmt.getLong(0),
        programId = stmt.getLong(1),
        countryId = stmt.getText(2),
        recipientType = stmt.getText(3),
        recipientRefId = stmt.getNullableLong(4),
        recipientName = stmt.getText(5),
        amount = stmt.getLong(6),
        fiscalYear = stmt.getInt(7),
        outcomeNote = stmt.getText(8),
      )
    }

    val ppps = conn.queryList(SELECT_PPP_SQL) { stmt ->
      PublicPrivatePartnership(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        regionId = stmt.getNullableText(2),
        name = stmt.getText(3),
        sector = stmt.getEnum(4, PublicEnterpriseSector.TRANSPORTATION),
        privatePartnerName = stmt.getText(5),
        publicContribution = stmt.getLong(6),
        privateContribution = stmt.getLong(7),
        revenueSharePublicPct = stmt.getDouble(8),
        durationYears = stmt.getInt(9),
        startYear = stmt.getInt(10),
        serviceQualityIndex = stmt.getInt(11),
        annualPublicReturn = stmt.getLong(12),
        status = stmt.getText(13),
      )
    }

    val privatizationRecords = conn.queryList(SELECT_PRIVATIZATION_SQL) { stmt ->
      PrivatizationRecord(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        enterpriseId = stmt.getLong(2),
        enterpriseName = stmt.getText(3),
        transitionType = stmt.getEnum(4, OwnershipTransitionType.PARTIAL_PRIVATIZATION),
        ownershipSoldPct = stmt.getDouble(5),
        saleProceedsToTreasury = stmt.getLong(6),
        buyerName = stmt.getText(7),
        valuationAtSale = stmt.getLong(8),
        employmentImpact = stmt.getInt(9),
        approvalProcess = stmt.getText(10),
        year = stmt.getInt(11),
      )
    }

    val nationalizationRecords = conn.queryList(SELECT_NATIONALIZATION_SQL) { stmt ->
      NationalizationRecord(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        targetBusinessId = stmt.getNullableLong(2),
        targetName = stmt.getText(3),
        sector = stmt.getText(4),
        compensationPaid = stmt.getLong(5),
        assumedDebt = stmt.getLong(6),
        legalAuthority = stmt.getText(7),
        legislatureVoteMargin = stmt.getText(8),
        publicApprovalDelta = stmt.getInt(9),
        year = stmt.getInt(10),
      )
    }

    val economicPolicyHistory = conn.queryList(SELECT_ECON_HISTORY_SQL) { stmt ->
      EconomicPolicyHistoryEntry(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        year = stmt.getInt(2),
        policyArea = stmt.getText(3),
        title = stmt.getText(4),
        actorName = stmt.getText(5),
        actorOfficeTitle = stmt.getText(6),
        summary = stmt.getText(7),
        fiscalImpact = stmt.getLong(8),
        approvalImpact = stmt.getInt(9),
        outcomeStatus = stmt.getText(10),
      )
    }

    val economicIndicators = conn.queryList(SELECT_ECON_INDICATOR_SQL) { stmt ->
      EconomicIndicatorSnapshot(
        id = stmt.getLong(0),
        countryId = stmt.getText(1),
        fiscalYear = stmt.getInt(2),
        employmentRatePct = stmt.getDouble(3),
        unemploymentRatePct = stmt.getDouble(4),
        avgHouseholdIncome = stmt.getLong(5),
        consumptionIndex = stmt.getDouble(6),
        productivityIndex = stmt.getDouble(7),
        inflationPct = stmt.getDouble(8),
        gdpGrowthPct = stmt.getDouble(9),
        taxRevenue = stmt.getLong(10),
        govExpenditure = stmt.getLong(11),
        publicDebt = stmt.getLong(12),
        businessProfitabilityIndex = stmt.getDouble(13),
        competitionIndex = stmt.getDouble(14),
        regionalDisparityIndex = stmt.getDouble(15),
        publicApproval = stmt.getInt(16),
      )
    }

    return Stage4LoadedData(
      governanceRules = governanceRules,
      salaryStructures = salaryStructures,
      publicCompensationRecords = publicCompensationRecords,
      payCommissionProposals = payCommissionProposals,
      pensionPolicies = pensionPolicies,
      minimumWagePolicies = minimumWagePolicies,
      governmentBudgets = governmentBudgets,
      budgetAllocations = budgetAllocations,
      governmentRevenues = governmentRevenues,
      governmentDebt = governmentDebt,
      publicEnterprises = publicEnterprises,
      enterpriseOwnerships = enterpriseOwnerships,
      enterpriseFinancials = enterpriseFinancials,
      enterpriseEmployees = enterpriseEmployees,
      industrialPrograms = industrialPrograms,
      industrialSectors = industrialSectors,
      industrialZones = industrialZones,
      subsidyPrograms = subsidyPrograms,
      subsidyPayments = subsidyPayments,
      ppps = ppps,
      privatizationRecords = privatizationRecords,
      nationalizationRecords = nationalizationRecords,
      economicPolicyHistory = economicPolicyHistory,
      economicIndicators = economicIndicators,
    )
  }

  private inline fun <T> replaceRows(
    conn: SQLiteConnection,
    tableName: String,
    upsertSql: String,
    items: List<T>,
    crossinline bindItem: SQLiteStatement.(T) -> Unit,
  ) {
    conn.execSQL("DELETE FROM $tableName")
    conn.executeBatch(upsertSql, items) { item ->
      bindItem(item)
    }
  }

  private val UPSERT_GOVERNANCE_RULE_SQL = """
    INSERT INTO governance_rules (
      country_id, compensation_commission_independent, commission_name, legislative_approval_for_budget,
      nationalization_permitted, nationalization_approval_label, nationalization_requires_supermajority,
      privatization_approval_label, self_pay_raise_blocked, pay_review_cycle_years,
      base_consumption_tax_rate_pct, base_customs_duty_rate_pct
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(country_id) DO UPDATE SET
      compensation_commission_independent = excluded.compensation_commission_independent,
      commission_name = excluded.commission_name,
      legislative_approval_for_budget = excluded.legislative_approval_for_budget,
      nationalization_permitted = excluded.nationalization_permitted,
      nationalization_approval_label = excluded.nationalization_approval_label,
      nationalization_requires_supermajority = excluded.nationalization_requires_supermajority,
      privatization_approval_label = excluded.privatization_approval_label,
      self_pay_raise_blocked = excluded.self_pay_raise_blocked,
      pay_review_cycle_years = excluded.pay_review_cycle_years,
      base_consumption_tax_rate_pct = excluded.base_consumption_tax_rate_pct,
      base_customs_duty_rate_pct = excluded.base_customs_duty_rate_pct
  """.trimIndent()

  private val SELECT_GOVERNANCE_RULES_SQL = """
    SELECT country_id, compensation_commission_independent, commission_name, legislative_approval_for_budget,
           nationalization_permitted, nationalization_approval_label, nationalization_requires_supermajority,
           privatization_approval_label, self_pay_raise_blocked, pay_review_cycle_years,
           base_consumption_tax_rate_pct, base_customs_duty_rate_pct
    FROM governance_rules ORDER BY country_id ASC
  """.trimIndent()

  private val UPSERT_SALARY_STRUCTURE_SQL = """
    INSERT INTO salary_structures (
      id, country_id, category, grade_code, title, min_band_annual, max_band_annual,
      base_annual_salary, allowance_pct, bonus_max_pct, pension_contribution_pct,
      overtime_multiplier, seniority_step_pct, regional_cost_multiplier, headcount,
      last_reviewed_year, requires_commission_approval
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      base_annual_salary = excluded.base_annual_salary,
      allowance_pct = excluded.allowance_pct,
      bonus_max_pct = excluded.bonus_max_pct,
      pension_contribution_pct = excluded.pension_contribution_pct,
      regional_cost_multiplier = excluded.regional_cost_multiplier,
      headcount = excluded.headcount,
      last_reviewed_year = excluded.last_reviewed_year
  """.trimIndent()

  private val SELECT_SALARY_STRUCTURES_SQL = """
    SELECT id, country_id, category, grade_code, title, min_band_annual, max_band_annual,
           base_annual_salary, allowance_pct, bonus_max_pct, pension_contribution_pct,
           overtime_multiplier, seniority_step_pct, regional_cost_multiplier, headcount,
           last_reviewed_year, requires_commission_approval
    FROM salary_structures ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_EMP_COMP_SQL = """
    INSERT INTO employee_compensation (
      id, character_id, country_id, region_id, salary_structure_id, grade_code,
      monthly_salary, annual_salary, allowances_annual, bonuses_annual, overtime_annual,
      pension_accrued_annual, performance_rating, seniority_years, effective_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      monthly_salary = excluded.monthly_salary,
      annual_salary = excluded.annual_salary,
      allowances_annual = excluded.allowances_annual,
      bonuses_annual = excluded.bonuses_annual,
      overtime_annual = excluded.overtime_annual,
      pension_accrued_annual = excluded.pension_accrued_annual,
      performance_rating = excluded.performance_rating,
      seniority_years = excluded.seniority_years,
      effective_year = excluded.effective_year
  """.trimIndent()

  private val SELECT_EMP_COMP_SQL = """
    SELECT id, character_id, country_id, region_id, salary_structure_id, grade_code,
           monthly_salary, annual_salary, allowances_annual, bonuses_annual, overtime_annual,
           pension_accrued_annual, performance_rating, seniority_years, effective_year
    FROM employee_compensation ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_PAY_COMM_SQL = """
    INSERT INTO public_pay_commissions (
      id, country_id, proposed_by_char_id, proposer_office_title, target_category,
      proposed_adjustment_pct, status, commission_review_notes, fiscal_cost_annual,
      proposed_year, resolved_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      status = excluded.status,
      commission_review_notes = excluded.commission_review_notes,
      resolved_year = excluded.resolved_year
  """.trimIndent()

  private val SELECT_PAY_COMM_SQL = """
    SELECT id, country_id, proposed_by_char_id, proposer_office_title, target_category,
           proposed_adjustment_pct, status, commission_review_notes, fiscal_cost_annual,
           proposed_year, resolved_year
    FROM public_pay_commissions ORDER BY id DESC
  """.trimIndent()

  private val UPSERT_PENSION_SQL = """
    INSERT INTO pension_policies (
      id, country_id, name, eligibility_age, replacement_rate_pct,
      employer_contribution_pct, employee_contribution_pct, annual_budget_cost, last_updated_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      eligibility_age = excluded.eligibility_age,
      replacement_rate_pct = excluded.replacement_rate_pct,
      employer_contribution_pct = excluded.employer_contribution_pct,
      employee_contribution_pct = excluded.employee_contribution_pct,
      annual_budget_cost = excluded.annual_budget_cost,
      last_updated_year = excluded.last_updated_year
  """.trimIndent()

  private val SELECT_PENSION_SQL = """
    SELECT id, country_id, name, eligibility_age, replacement_rate_pct,
           employer_contribution_pct, employee_contribution_pct, annual_budget_cost, last_updated_year
    FROM pension_policies ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_MIN_WAGE_SQL = """
    INSERT INTO minimum_wage_policies (
      id, country_id, region_id, sector, label, minimum_monthly_wage, minimum_annual_wage,
      overtime_multiplier, max_weekly_hours, employer_contribution_pct, mandatory_pension_pct,
      paid_leave_days, effective_year, next_review_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      minimum_monthly_wage = excluded.minimum_monthly_wage,
      minimum_annual_wage = excluded.minimum_annual_wage,
      overtime_multiplier = excluded.overtime_multiplier,
      max_weekly_hours = excluded.max_weekly_hours,
      employer_contribution_pct = excluded.employer_contribution_pct,
      mandatory_pension_pct = excluded.mandatory_pension_pct,
      paid_leave_days = excluded.paid_leave_days,
      effective_year = excluded.effective_year,
      next_review_year = excluded.next_review_year
  """.trimIndent()

  private val SELECT_MIN_WAGE_SQL = """
    SELECT id, country_id, region_id, sector, label, minimum_monthly_wage, minimum_annual_wage,
           overtime_multiplier, max_weekly_hours, employer_contribution_pct, mandatory_pension_pct,
           paid_leave_days, effective_year, next_review_year
    FROM minimum_wage_policies ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_BUDGET_SQL = """
    INSERT INTO government_budgets (
      id, country_id, fiscal_year, status, projected_revenue, actual_revenue,
      approved_expenditure_cap, actual_expenditure, surplus_or_deficit, approved_by_legislature,
      multi_year_projection_note
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      status = excluded.status,
      projected_revenue = excluded.projected_revenue,
      actual_revenue = excluded.actual_revenue,
      approved_expenditure_cap = excluded.approved_expenditure_cap,
      actual_expenditure = excluded.actual_expenditure,
      surplus_or_deficit = excluded.surplus_or_deficit,
      approved_by_legislature = excluded.approved_by_legislature,
      multi_year_projection_note = excluded.multi_year_projection_note
  """.trimIndent()

  private val SELECT_BUDGET_SQL = """
    SELECT id, country_id, fiscal_year, status, projected_revenue, actual_revenue,
           approved_expenditure_cap, actual_expenditure, surplus_or_deficit,
           approved_by_legislature, multi_year_projection_note
    FROM government_budgets ORDER BY fiscal_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_BUDGET_ALLOC_SQL = """
    INSERT INTO budget_allocations (
      id, budget_id, country_id, fiscal_year, department, allocated_amount, spent_amount, multi_year_target_pct
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      allocated_amount = excluded.allocated_amount,
      spent_amount = excluded.spent_amount,
      multi_year_target_pct = excluded.multi_year_target_pct
  """.trimIndent()

  private val SELECT_BUDGET_ALLOC_SQL = """
    SELECT id, budget_id, country_id, fiscal_year, department, allocated_amount, spent_amount, multi_year_target_pct
    FROM budget_allocations ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_GOV_REV_SQL = """
    INSERT INTO government_revenue (
      id, country_id, fiscal_year, income_tax, corporate_tax, consumption_tax,
      customs_duties, soe_dividends, service_fees, asset_sales, total_revenue
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      income_tax = excluded.income_tax,
      corporate_tax = excluded.corporate_tax,
      consumption_tax = excluded.consumption_tax,
      customs_duties = excluded.customs_duties,
      soe_dividends = excluded.soe_dividends,
      service_fees = excluded.service_fees,
      asset_sales = excluded.asset_sales,
      total_revenue = excluded.total_revenue
  """.trimIndent()

  private val SELECT_GOV_REV_SQL = """
    SELECT id, country_id, fiscal_year, income_tax, corporate_tax, consumption_tax,
           customs_duties, soe_dividends, service_fees, asset_sales, total_revenue
    FROM government_revenue ORDER BY fiscal_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_GOV_DEBT_SQL = """
    INSERT INTO government_debt (
      id, country_id, total_public_debt, annual_interest_rate_pct, annual_debt_service,
      credit_rating, bond_yield_pct, deficit_this_year, fiscal_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      total_public_debt = excluded.total_public_debt,
      annual_interest_rate_pct = excluded.annual_interest_rate_pct,
      annual_debt_service = excluded.annual_debt_service,
      credit_rating = excluded.credit_rating,
      bond_yield_pct = excluded.bond_yield_pct,
      deficit_this_year = excluded.deficit_this_year,
      fiscal_year = excluded.fiscal_year
  """.trimIndent()

  private val SELECT_GOV_DEBT_SQL = """
    SELECT id, country_id, total_public_debt, annual_interest_rate_pct, annual_debt_service,
           credit_rating, bond_yield_pct, deficit_this_year, fiscal_year
    FROM government_debt ORDER BY fiscal_year DESC, id DESC LIMIT 1
  """.trimIndent()

  private val UPSERT_SOE_SQL = """
    INSERT INTO public_enterprises (
      id, country_id, region_id, name, sector, ownership_structure, government_ownership_pct,
      private_ownership_pct, appointed_director_name, director_competence, strategic_mandate,
      assets, liabilities, debt, cash_reserve, annual_revenue, annual_costs, annual_profit_or_loss,
      workforce_count, wage_per_employee_annual, productivity_index, production_output_index,
      market_share_pct, public_service_obligation_score, founded_year, status
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      ownership_structure = excluded.ownership_structure,
      government_ownership_pct = excluded.government_ownership_pct,
      private_ownership_pct = excluded.private_ownership_pct,
      appointed_director_name = excluded.appointed_director_name,
      director_competence = excluded.director_competence,
      strategic_mandate = excluded.strategic_mandate,
      assets = excluded.assets,
      liabilities = excluded.liabilities,
      debt = excluded.debt,
      cash_reserve = excluded.cash_reserve,
      annual_revenue = excluded.annual_revenue,
      annual_costs = excluded.annual_costs,
      annual_profit_or_loss = excluded.annual_profit_or_loss,
      workforce_count = excluded.workforce_count,
      wage_per_employee_annual = excluded.wage_per_employee_annual,
      productivity_index = excluded.productivity_index,
      production_output_index = excluded.production_output_index,
      market_share_pct = excluded.market_share_pct,
      status = excluded.status
  """.trimIndent()

  private val SELECT_SOE_SQL = """
    SELECT id, country_id, region_id, name, sector, ownership_structure, government_ownership_pct,
           private_ownership_pct, appointed_director_name, director_competence, strategic_mandate,
           assets, liabilities, debt, cash_reserve, annual_revenue, annual_costs, annual_profit_or_loss,
           workforce_count, wage_per_employee_annual, productivity_index, production_output_index,
           market_share_pct, public_service_obligation_score, founded_year, status
    FROM public_enterprises ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_SOE_OWN_SQL = """
    INSERT INTO enterprise_ownership (
      id, enterprise_id, owner_type, owner_name, ownership_pct, effective_year
    ) VALUES (?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_SOE_OWN_SQL = """
    SELECT id, enterprise_id, owner_type, owner_name, ownership_pct, effective_year
    FROM enterprise_ownership ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_SOE_FIN_SQL = """
    INSERT INTO enterprise_financial_records (
      id, enterprise_id, fiscal_year, revenue, payroll_cost, operating_cost, debt_service_cost,
      profit_or_loss, dividend_paid_to_treasury, treasury_bailout_received, assets, liabilities
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_SOE_FIN_SQL = """
    SELECT id, enterprise_id, fiscal_year, revenue, payroll_cost, operating_cost, debt_service_cost,
           profit_or_loss, dividend_paid_to_treasury, treasury_bailout_received, assets, liabilities
    FROM enterprise_financial_records ORDER BY fiscal_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_SOE_EMP_SQL = """
    INSERT INTO enterprise_employees (
      id, enterprise_id, grade_code, role_category, headcount, avg_annual_wage
    ) VALUES (?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_SOE_EMP_SQL = """
    SELECT id, enterprise_id, grade_code, role_category, headcount, avg_annual_wage
    FROM enterprise_employees ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_IND_PROG_SQL = """
    INSERT INTO industrial_programs (
      id, country_id, region_id, name, focus, target_sector, total_budget, spent_budget,
      annual_allocation, start_year, duration_years, lag_years, eligible_recipients_summary,
      objective_summary, gdp_impact_accumulated, productivity_gain_pct, jobs_created, export_boost_pct, status
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_IND_PROG_SQL = """
    SELECT id, country_id, region_id, name, focus, target_sector, total_budget, spent_budget,
           annual_allocation, start_year, duration_years, lag_years, eligible_recipients_summary,
           objective_summary, gdp_impact_accumulated, productivity_gain_pct, jobs_created, export_boost_pct, status
    FROM industrial_programs ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_IND_SEC_SQL = """
    INSERT INTO industrial_sectors (
      id, country_id, sector_name, output_index, employment_share_pct,
      productivity_index, export_competitiveness, fiscal_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_IND_SEC_SQL = """
    SELECT id, country_id, sector_name, output_index, employment_share_pct,
           productivity_index, export_competitiveness, fiscal_year
    FROM industrial_sectors ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_IND_ZONE_SQL = """
    INSERT INTO industrial_zones (
      id, country_id, region_id, name, primary_sector, infrastructure_level,
      tenant_companies_count, employment_count, tax_incentive_pct, annual_output_value, established_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_IND_ZONE_SQL = """
    SELECT id, country_id, region_id, name, primary_sector, infrastructure_level,
           tenant_companies_count, employment_count, tax_incentive_pct, annual_output_value, established_year
    FROM industrial_zones ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_SUBSIDY_PROG_SQL = """
    INSERT INTO subsidy_programs (
      id, country_id, region_id, name, category, eligibility_rule, annual_budget,
      disbursed_this_year, total_disbursed, duration_years, start_year, next_review_year,
      recipient_count, outcome_score, is_active
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_SUBSIDY_PROG_SQL = """
    SELECT id, country_id, region_id, name, category, eligibility_rule, annual_budget,
           disbursed_this_year, total_disbursed, duration_years, start_year, next_review_year,
           recipient_count, outcome_score, is_active
    FROM subsidy_programs ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_SUBSIDY_PAY_SQL = """
    INSERT INTO subsidy_payments (
      id, program_id, country_id, recipient_type, recipient_ref_id,
      recipient_name, amount, fiscal_year, outcome_note
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_SUBSIDY_PAY_SQL = """
    SELECT id, program_id, country_id, recipient_type, recipient_ref_id,
           recipient_name, amount, fiscal_year, outcome_note
    FROM subsidy_payments ORDER BY fiscal_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_PRIVATIZATION_SQL = """
    INSERT INTO privatization_records (
      id, country_id, enterprise_id, enterprise_name, transition_type, ownership_sold_pct,
      sale_proceeds_to_treasury, buyer_name, valuation_at_sale, employment_impact, approval_process, year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_PRIVATIZATION_SQL = """
    SELECT id, country_id, enterprise_id, enterprise_name, transition_type, ownership_sold_pct,
           sale_proceeds_to_treasury, buyer_name, valuation_at_sale, employment_impact, approval_process, year
    FROM privatization_records ORDER BY year DESC, id DESC
  """.trimIndent()

  private val UPSERT_NATIONALIZATION_SQL = """
    INSERT INTO nationalization_records (
      id, country_id, target_business_id, target_name, sector, compensation_paid,
      assumed_debt, legal_authority, legislature_vote_margin, public_approval_delta, year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_NATIONALIZATION_SQL = """
    SELECT id, country_id, target_business_id, target_name, sector, compensation_paid,
           assumed_debt, legal_authority, legislature_vote_margin, public_approval_delta, year
    FROM nationalization_records ORDER BY year DESC, id DESC
  """.trimIndent()

  private val UPSERT_PPP_SQL = """
    INSERT INTO public_private_partnerships (
      id, country_id, region_id, name, sector, private_partner_name, public_contribution,
      private_contribution, revenue_share_public_pct, duration_years, start_year,
      service_quality_index, annual_public_return, status
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_PPP_SQL = """
    SELECT id, country_id, region_id, name, sector, private_partner_name, public_contribution,
           private_contribution, revenue_share_public_pct, duration_years, start_year,
           service_quality_index, annual_public_return, status
    FROM public_private_partnerships ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_ECON_HISTORY_SQL = """
    INSERT INTO economic_policy_history (
      id, country_id, year, policy_area, title, actor_name, actor_office_title,
      summary, fiscal_impact, approval_impact, outcome_status
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_ECON_HISTORY_SQL = """
    SELECT id, country_id, year, policy_area, title, actor_name, actor_office_title,
           summary, fiscal_impact, approval_impact, outcome_status
    FROM economic_policy_history ORDER BY year DESC, id DESC
  """.trimIndent()

  private val UPSERT_ECON_INDICATOR_SQL = """
    INSERT INTO economic_indicators (
      id, country_id, fiscal_year, employment_rate_pct, unemployment_rate_pct,
      avg_household_income, consumption_index, productivity_index, inflation_pct, gdp_growth_pct,
      tax_revenue, gov_expenditure, public_debt, business_profitability_index,
      competition_index, regional_disparity_index, public_approval
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  """.trimIndent()

  private val SELECT_ECON_INDICATOR_SQL = """
    SELECT id, country_id, fiscal_year, employment_rate_pct, unemployment_rate_pct,
           avg_household_income, consumption_index, productivity_index, inflation_pct, gdp_growth_pct,
           tax_revenue, gov_expenditure, public_debt, business_profitability_index,
           competition_index, regional_disparity_index, public_approval
    FROM economic_indicators ORDER BY fiscal_year DESC, id DESC
  """.trimIndent()
}
