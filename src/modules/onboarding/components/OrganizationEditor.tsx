import { useEffect, useRef, useState } from 'react'
import { FormField } from '@/components/ui/FormField'
import { GlassButton } from '@/components/ui/GlassButton'
import { GlassFormDialog } from '@/components/ui/GlassFormDialog'
import { TextField } from '@/components/ui/TextField'
import { organizationFieldError, type CompanyDraft } from '../services/onboardingApi'

type CompanyEntry = CompanyDraft & { id: string }
type GroupEntry = { id: string; name: string; companies: CompanyEntry[] }

export type OrganizationDraft = {
  groups: GroupEntry[]
  independentCompanies: CompanyEntry[]
}

type OrganizationDialog =
  | { kind: 'details'; groupId: string }
  | { kind: 'group'; id?: string; name: string }
  | { kind: 'company'; id?: string; groupId?: string; name: string; code: string }

type ListEntry = { id: string; name: string; detail: string; readOnly?: boolean }

function OrganizationList({ entries, label, empty, onOpen }: {
  entries: ListEntry[]
  label: string
  empty: string
  onOpen: (id: string) => void
}) {
  const listRef = useRef<HTMLUListElement>(null)
  const previousCount = useRef(entries.length)

  useEffect(() => {
    const list = listRef.current
    if (list && entries.length > previousCount.current) list.scrollTop = list.scrollHeight
    previousCount.current = entries.length
  }, [entries.length])

  return (
    <ul ref={listRef} className="onboarding-organization-list" aria-label={label}>
      {entries.length ? entries.map(({ id, name, detail, readOnly }) => (
        <li key={id}>
          {readOnly ? (
            <div className="onboarding-organization-row onboarding-organization-row--read-only">
              <span className="onboarding-organization-name" title={name}>{name}</span>
              <span className="onboarding-organization-detail" title={detail}>{detail}</span>
            </div>
          ) : <GlassButton className="onboarding-organization-row" aria-haspopup="dialog" onClick={() => onOpen(id)}>
            <span className="onboarding-organization-name" title={name}>{name}</span>
            <span className="onboarding-organization-detail" title={detail}>{detail}</span>
            <span aria-hidden="true">›</span>
          </GlassButton>}
        </li>
      )) : <li className="onboarding-list-empty">{empty}</li>}
    </ul>
  )
}

function companyRows(companies: CompanyEntry[], lockedIds: ReadonlySet<string>) {
  return companies.map(({ id, name, code }) => ({ id, name, detail: code, readOnly: lockedIds.has(id) }))
}

function editorErrors(dialog: OrganizationDialog | null, draft: OrganizationDraft) {
  if (dialog?.kind === 'group') {
    const others = draft.groups.filter(group => group.id !== dialog.id)
    return {
      name: organizationFieldError(dialog.name, 'Group name', new Set(others.map(group => group.name.trim().toLowerCase()))),
      code: '',
    }
  }
  if (dialog?.kind === 'company') {
    const others = [...draft.groups.flatMap(group => group.companies), ...draft.independentCompanies]
      .filter(company => company.id !== dialog.id)
    return {
      name: organizationFieldError(dialog.name, 'Company name', new Set(others.map(company => company.name.trim().toLowerCase()))),
      code: organizationFieldError(dialog.code, 'Company code', new Set(others.map(company => company.code.trim().toLowerCase()))),
    }
  }
  return { name: '', code: '' }
}

export function OrganizationEditor({ draft, lockedIds, onChange, onDialogChange }: {
  draft: OrganizationDraft
  /** Groups and companies that cannot be changed or removed. A locked group still takes new companies. */
  lockedIds: ReadonlySet<string>
  onChange: (draft: OrganizationDraft) => void
  onDialogChange: (open: boolean) => void
}) {
  const { groups, independentCompanies } = draft
  const [dialog, setDialog] = useState<OrganizationDialog | null>(null)
  const [blurred, setBlurred] = useState({ name: false, code: false })
  const errors = editorErrors(dialog, draft)
  const invalid = Boolean(errors.name || errors.code)
  const dialogBody = useRef<HTMLDivElement>(null)
  const dialogKind = dialog?.kind

  useEffect(() => {
    if (dialogKind) dialogBody.current?.querySelector<HTMLElement>('input, button')?.focus()
  }, [dialogKind])

  function openDialog(next: OrganizationDialog | null) {
    setBlurred({ name: false, code: false })
    onDialogChange(Boolean(next))
    setDialog(next)
  }

  function companiesIn(groupId?: string) {
    return groupId ? groups.find(({ id }) => id === groupId)?.companies ?? [] : independentCompanies
  }

  function updateCompanies(groupId: string | undefined, companies: CompanyEntry[]) {
    if (groupId) {
      onChange({ ...draft, groups: groups.map((group) => group.id === groupId ? { ...group, companies } : group) })
    } else {
      onChange({ ...draft, independentCompanies: companies })
    }
  }

  function editCompany(groupId?: string, companyId?: string) {
    const company = companiesIn(groupId).find(({ id }) => id === companyId)
    openDialog({ kind: 'company', groupId, id: company?.id, name: company?.name ?? '', code: company?.code ?? '' })
  }

  function returnFromEditor() {
    const groupId = dialog?.kind === 'company' ? dialog.groupId : dialog?.kind === 'group' ? dialog.id : undefined
    openDialog(groupId ? { kind: 'details', groupId } : null)
  }

  function saveEditor() {
    if (invalid || (dialog?.kind !== 'group' && dialog?.kind !== 'company')) return
    const name = dialog.name.trim()
    if (dialog.kind === 'group') {
      const updated = dialog.id
        ? groups.map((group) => group.id === dialog.id ? { ...group, name } : group)
        : [...groups, { id: crypto.randomUUID(), name, companies: [] }]
      onChange({ ...draft, groups: updated })
    } else {
      const code = dialog.code.trim()
      const companies = companiesIn(dialog.groupId)
      const updated = dialog.id
        ? companies.map((company) => company.id === dialog.id ? { ...company, name, code } : company)
        : [...companies, { id: crypto.randomUUID(), name, code }]
      updateCompanies(dialog.groupId, updated)
    }
    returnFromEditor()
  }

  function removeEntry() {
    if (dialog?.kind === 'group') {
      onChange({ ...draft, groups: groups.filter(({ id }) => id !== dialog.id) })
      openDialog(null)
    } else if (dialog?.kind === 'company') {
      updateCompanies(dialog.groupId, companiesIn(dialog.groupId).filter(({ id }) => id !== dialog.id))
      returnFromEditor()
    }
  }

  const selectedGroup = dialog?.kind === 'details' ? groups.find(({ id }) => id === dialog.groupId) : undefined
  const entryEditor = dialog?.kind === 'group' || dialog?.kind === 'company' ? dialog : null
  const entryLabel = entryEditor?.kind === 'group' ? 'Group' : 'Company'
  const nameError = blurred.name || entryEditor?.name ? errors.name : ''
  const codeError = blurred.code || (entryEditor?.kind === 'company' && entryEditor.code) ? errors.code : ''

  return (
    <div className="onboarding-form-section onboarding-organization">
      <section className="onboarding-groups" aria-labelledby="groups-heading">
        <header className="onboarding-section-heading">
          <h2 id="groups-heading">Groups</h2>
          <GlassButton aria-haspopup="dialog" onClick={() => openDialog({ kind: 'group', name: '' })}>+ Add Group</GlassButton>
        </header>
        <OrganizationList
          label="Groups"
          empty="No groups yet."
          entries={groups.map(({ id, name, companies }) => ({ id, name, detail: `${companies.length} ${companies.length === 1 ? 'company' : 'companies'}` }))}
          onOpen={(groupId) => openDialog({ kind: 'details', groupId })}
        />
      </section>

      <section className="onboarding-independent-companies" aria-labelledby="independent-heading">
        <header className="onboarding-section-heading">
          <h2 id="independent-heading">Independent Companies</h2>
          <GlassButton aria-label="Add Independent Company" aria-haspopup="dialog" onClick={() => editCompany()}>+ Add Company</GlassButton>
        </header>
        <OrganizationList label="Independent Companies" empty="No independent companies yet."
          entries={companyRows(independentCompanies, lockedIds)} onOpen={(id) => editCompany(undefined, id)} />
      </section>

      {lockedIds.size > 0 && (
        <p className="onboarding-action-feedback onboarding-organization-note">
          You can add groups and companies. Existing ones can’t be changed here.
        </p>
      )}

      <GlassFormDialog
        open={Boolean(selectedGroup || entryEditor)}
        className="onboarding-organization-dialog"
        title={selectedGroup?.name ?? `${entryEditor?.id ? 'Edit' : 'Add'} ${entryLabel}`}
        confirmDisabled={invalid}
        hideConfirm={Boolean(selectedGroup)}
        confirmLabel="Save"
        cancelLabel={selectedGroup ? 'Done' : 'Cancel'}
        onConfirm={saveEditor}
        onCancel={returnFromEditor}
        description={selectedGroup ? (
          <div className="onboarding-dialog-body" ref={dialogBody}>
            <header className="onboarding-section-heading">
              <h4>Companies</h4>
              <GlassButton onClick={() => editCompany(selectedGroup.id)}>+ Add Company</GlassButton>
            </header>
            <OrganizationList key={selectedGroup.id} label={`Companies in ${selectedGroup.name}`} empty="No companies yet."
              entries={companyRows(selectedGroup.companies, lockedIds)} onOpen={(id) => editCompany(selectedGroup.id, id)} />
            {!lockedIds.has(selectedGroup.id) && (
              <div><GlassButton onClick={() => openDialog({ kind: 'group', id: selectedGroup.id, name: selectedGroup.name })}>Edit Group</GlassButton></div>
            )}
          </div>
        ) : entryEditor && (
          <div className="onboarding-dialog-body" ref={dialogBody} onKeyDown={(event) => {
            if (event.key === 'Enter' && !event.nativeEvent.isComposing && event.target instanceof HTMLInputElement) {
              event.preventDefault()
              saveEditor()
            }
          }}>
            {entryEditor.kind === 'company' && (
              <FormField htmlFor="onboarding-company-code" label="Company Code" error={codeError}>
                <TextField id="onboarding-company-code" value={entryEditor.code} required
                  hasError={Boolean(codeError)} aria-invalid={Boolean(codeError)}
                  aria-describedby={codeError ? 'onboarding-company-code-error' : undefined}
                  onBlur={() => setBlurred(current => ({ ...current, code: true }))}
                  onChange={(event) => setDialog({ ...entryEditor, code: event.target.value })} />
              </FormField>
            )}
            <FormField htmlFor="onboarding-entry-name" label={`${entryLabel} Name`} error={nameError}>
              <TextField id="onboarding-entry-name" value={entryEditor.name} required
                hasError={Boolean(nameError)} aria-invalid={Boolean(nameError)}
                aria-describedby={nameError ? 'onboarding-entry-name-error' : undefined}
                onBlur={() => setBlurred(current => ({ ...current, name: true }))}
                onChange={(event) => setDialog({ ...entryEditor, name: event.target.value })} />
            </FormField>
            {entryEditor.id && <div><GlassButton onClick={removeEntry}>Remove {entryLabel}</GlassButton></div>}
          </div>
        )}
      />
    </div>
  )
}
