// Entirely synthetic UI-review records. Never replace these with dump exports,
// identifiers or client data. Runtime source integration belongs to a later phase.
const aml = (id, label, remarks = "") => ({ id, code: id, label, remarks });
const tax = (id, label, remarks = "") => ({ id, code: id, label, remarks });
const person = (id, name, idNumber, extra = {}) => ({
  id, name, idNumber, kind: "PERSON", role: "Account holder", source: "GOLD",
  birthDate: "1986-05-14", gender: "Female", nationality: "Singapore", birthCountry: "Singapore",
  residenceCountry: "Singapore", telephoneCountry: "+65", telephone: "6000 0101",
  email: "review.person@example.invalid", address: ["1 Example Street", "#01-01"], postalCode: "000001",
  addressCountry: "Singapore", addressType: "Local", idExpiry: null, expiryStatus: "Not recorded",
  prStatus: "No", occupation: "Professional", employer: "Example Services Pte Ltd",
  employerAddress: "2 Example Avenue, Singapore 000002", appointments: [], fundSources: [],
  amlRisks: [], taxRisks: [], formerNames: [], employerCountry: "Singapore",
  utradeAccess: "Not recorded", utradeLogin: null, additionalInfo: null,
  declarations: { exDelinquent: false, exBankrupt: false, delinquent: false, bankrupt: false }, ...extra,
});
const company = (id, name, idNumber, extra = {}) => ({
  ...person(id, name, idNumber), kind: "ORGANISATION", role: "Corporate applicant",
  incorporationDate: "2016-08-18", incorporationCountry: "Singapore", email: "review.company@example.invalid",
  address: ["20 Example Business Park", "#08-01"], postalCode: "000020", ...extra,
});
const alex = () => person("owner-alex", "Alex Tan", "DEMO-PERSON-001", {
  amlRisks: [aml("AML-PEP", "Politically exposed person", "Review supporting declaration.")],
  taxRisks: [tax("TAX-OBLIGATION", "Global tax obligation countries", "Tax declaration requires periodic review.")],
});
const mira = () => person("owner-mira", "Mira Lee", "DEMO-PERSON-002", { birthDate: "1990-09-23", email: "mira@example.invalid" });
const orchard = () => company("owner-orchard", "Orchard Example Pte Ltd", "DEMO-COMPANY-001", {
  amlRisks: [aml("AML-MONITOR", "Increased monitoring")],
  taxRisks: [tax("TAX-OBLIGATION", "Global tax obligation countries")],
});
const account = (id, type, number, name, owners, extra = {}) => ({
  id, type, number, name, owners, people: [], status: "ACTIVE", amlHigh: false, taxHigh: false,
  dealerCode: "DEMO-TR01", dealerName: "Sample Trading Representative", openedDate: "2022-06-10",
  lastTradeDate: "2026-10-21", specialIndicators: ["No special indicator recorded"],
  businessCountries: [], vulnerableBusinesses: [], formerNames: [],
  declarations: { exDelinquent: false, exBankrupt: false, delinquent: false, bankrupt: false },
  remarks: "Illustrative CDB details for interface review.", edInCharge: "Sample executive director",
  suspensionDate: null, poaExpiryDate: null, natureOfBusiness: "Not recorded",
  mailingAddress: ["10 Example Mailing Road", "#02-01", "Singapore 000010"], mailingCountry: "Singapore", ...extra,
});

const base = [
  account("individual-alex-main", "individual", "DEMO-100001", "Alex Tan", [alex()], { amlHigh: true, taxHigh: true }),
  account("individual-alex-other", "individual", "DEMO-100002", "Alex Tan — second account", [{ ...alex(), id: "owner-alex-other" }]),
  account("individual-mira", "individual", "DEMO-100003", "Mira Lee", [mira()], { taxHigh: null }),
  account("joint-alex-mira", "joint", "DEMO-200001", "Alex Tan / Mira Lee", [
    { ...alex(), id: "holder-alex", role: "First holder" },
    { ...mira(), id: "holder-mira", role: "Second holder", taxRisks: [tax("TAX-REVIEW", "Tax residency review", "Second-holder declaration.")] },
  ], { amlHigh: true, amlRisks: [aml("AML-MONITOR", "Increased monitoring", "Joint account-level assignment; independent of either holder.")], taxRisks: [] }),
  account("corporate-orchard", "corporate", "DEMO-300001", "Orchard Example Pte Ltd", [orchard()], {
    amlHigh: true, taxHigh: true, businessCountries: ["Singapore", "Malaysia"], formerNames: ["Orchard Sample Trading Pte Ltd"],
    people: [
      person("director-sam", "Sam Koh", "DEMO-PERSON-003", { role: "Director / beneficial owner", appointments: ["Director", "Beneficial owner"], fundSources: ["Business income"], shareholding: { value: "30", unit: "PERCENT" }, taxRisks: [tax("TAX-REVIEW", "Tax residency review")], amlRisks: [aml("AML-PEP", "Politically exposed person")] }),
      company("corporate-holder", "Example Holdings Ltd", "DEMO-ENTITY-001", { role: "Corporate shareholder", source: "LEGACY", appointments: ["Shareholder"], shareholding: { value: "15000", unit: null }, goldLinked: false, email: null, telephone: null, incorporationCountrySource: "LEGACY" }),
    ],
    relationships: [{ from: "Sam Koh", to: "Orchard Example Pte Ltd", label: "Director and beneficial owner" }],
  }),
  account("third-party-alex", "third-party", "DEMO-400001", "Alex Tan — authorised third party", [{ ...alex(), id: "tp-owner-alex" }], {
    amlHigh: null, taxHigh: null,
    people: [person("authorised-jamie", "Jamie Lim", "DEMO-PERSON-004", {
      role: "Authorised third party", source: "LEGACY", goldLinked: false, birthDate: "1989-03-12",
      email: "jamie@example.invalid", authorisationStatus: "Active", authorisationTypes: ["Authorised third party", "Power of attorney"],
      emailAddresses: [{ email: "jamie@example.invalid", primary: true }, { email: "jamie.other@example.invalid", primary: false }],
      amlRisks: [aml("AML-MONITOR", "Increased monitoring")], taxRisks: [tax("TAX-OBLIGATION", "Global tax obligation countries")],
    })],
    pershingReference: "DEMO-PERSHING-001", declaredAccounts: ["DEMO-700001"],
    relationships: [
      { from: "Alex Tan", to: "Jamie Lim", label: "Account holder → authorised person · family" },
      { from: "Alex Tan", to: "Sample Trading Representative", label: "Account holder → servicing TR · business" },
      { from: "Jamie Lim", to: "Sample Trading Representative", label: "Authorised person → servicing TR · business" },
    ],
  }),
  account("estate-robin", "estate-trustee", "DEMO-500001", "Estate of Robin Ong", [person("estate-robin-subject", "Robin Ong", "DEMO-PERSON-005", { role: "Estate account subject", birthDate: "1955-11-02" })], {
    people: [person("trustee-taylor", "Taylor Ong", "DEMO-PERSON-006", { role: "Trustee", appointments: ["Trustee", "Administrator"], source: "LEGACY", goldLinked: false, birthDate: "1982-07-08", email: "taylor@example.invalid", occupation: "Consultant", employer: "Example Advisory Pte Ltd", taxRisks: [tax("TAX-REVIEW", "Tax residency review")], amlRisks: [aml("AML-MONITOR", "Increased monitoring")] })],
    relationships: [{ from: "Taylor Ong", to: "Estate of Robin Ong", label: "Trustee appointment" }],
  }),
  account("da-individual-alex", "da-sub", "7001-0001-0001", "DA individual — Alex Tan", [{ ...alex(), id: "da-applicant-alex", role: "First applicant" }, { ...mira(), id: "da-applicant-mira", role: "Second applicant" }], { daKind: "INDIVIDUAL", amlHigh: true, taxHigh: true, numberParts: ["7001", "0001", "0001"] }),
  account("da-corporate-orchard", "da-sub", "7001-0001-0002", "DA corporate — Orchard Example", [{ ...orchard(), id: "da-company-orchard" }], {
    daKind: "CORPORATE", numberParts: ["7001", "0001", "0002"], businessCountries: ["Singapore"],
    people: [person("da-director-sam", "Sam Koh", "DEMO-PERSON-003", { role: "Corporate person", appointments: ["Director"], taxRisks: [tax("TAX-REVIEW", "Tax residency review")] })],
  }),
];

for (let index = 4; index <= 12; index++) {
  base.push(account(`individual-sample-${index}`, "individual", `DEMO-1000${String(index).padStart(2, "0")}`, `Sample client ${index}`, [person(`sample-owner-${index}`, `Sample client ${index}`, `DEMO-IDENTITY-${String(index).padStart(3, "0")}`)], {
    status: index === 12 ? "ARCHIVED" : "ACTIVE", amlHigh: index === 5 ? true : false, taxHigh: index === 6 ? true : index === 7 ? null : false,
  }));
}

export const CDB_REVIEW_ACCOUNTS = Object.freeze(base);
export const CDB_REVIEW_HISTORY = Object.freeze([
  { id: "review-audit-3", when: "2026-11-12T03:20:00Z", actor: "Sample reviewer", kind: "UPDATE", label: "CDD declaration updated", before: { Remarks: "Periodic review due" }, after: { Remarks: "Supporting declaration reviewed" } },
  { id: "review-audit-2", when: "2026-11-11T06:25:00Z", actor: "Migration service", kind: "MAINTENANCE", label: "Account number copy aligned", before: { "Account number": "Not recorded" }, after: { "Account number": "Same verified account number" } },
  { id: "review-audit-1", when: "2026-11-10T02:00:00Z", actor: "Migration service", kind: "MIGRATION_BASELINE", label: "Legacy baseline imported", before: null, after: { Source: "Verified legacy record", Linkages: "Original parent IDs retained" } },
]);
