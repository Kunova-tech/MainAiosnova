import type { CompanyDraft, Organizations } from '../services/onboardingApi'

function Companies({ companies, empty }: { companies: CompanyDraft[]; empty: string }) {
  if (!companies.length) return <p className="onboarding-action-feedback">{empty}</p>
  return (
    <ul className="onboarding-summary-list">
      {companies.map(({ code, name }) => <li key={code}>{name} <span className="onboarding-organization-detail">{code}</span></li>)}
    </ul>
  )
}

export function OrganizationSummary({ organizations: { groups, independentCompanies } }: { organizations: Organizations }) {
  return (
    <div className="onboarding-summary">
      {groups.map(group => (
        <section key={group.name}>
          <h3>{group.name}</h3>
          <Companies companies={group.companies} empty="No companies in this group." />
        </section>
      ))}
      {independentCompanies.length > 0 && (
        <section>
          <h3>Independent Companies</h3>
          <Companies companies={independentCompanies} empty="" />
        </section>
      )}
    </div>
  )
}
