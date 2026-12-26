import test from "node:test";
import assert from "node:assert/strict";
import { CDB_REVIEW_ACCOUNTS as accounts } from "../fixtures/cdbReviewData.js";
import { blankCdbFilters, cdbCalendarDate, cdbRiskSubjects, cdbTypeFromPath, filterCdbAccounts, multipleAccounts, normaliseCdbIdentity } from "../src/utils/cdbReviewModel.js";

const find = id => accounts.find(account => account.id === id);
test("multiple accounts crosses account types using one holder's exact ID", () => {
  const joint = find("joint-alex-mira");
  assert.deepEqual(multipleAccounts(accounts, joint, "holder-mira").map(item => item.account.id), ["individual-mira", "da-individual-alex"]);
  assert.deepEqual(multipleAccounts(accounts, joint, "holder-alex").map(item => item.account.id), ["individual-alex-main", "individual-alex-other", "third-party-alex", "da-individual-alex"]);
});
test("associated directors and authorised people cannot become ownership matches", () => {
  const corporate = find("corporate-orchard");
  assert.deepEqual(multipleAccounts(accounts, corporate, "director-sam"), []);
  assert.deepEqual(multipleAccounts(accounts, corporate, "owner-orchard").map(item => item.account.id), ["da-corporate-orchard"]);
  assert.deepEqual(multipleAccounts(accounts, find("third-party-alex"), "authorised-jamie"), []);
});
test("no grouping blank, masked, placeholder or numerically coerced IDs; preserve leading zeros", () => {
  for (const value of [null, undefined, 123, "", " ", "NIL", "N/A", "UNKNOWN", "****123", "MASKED", "0"]) assert.equal(normaliseCdbIdentity(value), "");
  assert.equal(normaliseCdbIdentity(" 00ab12 "), "00AB12");
  assert.notEqual(normaliseCdbIdentity("0012"), normaliseCdbIdentity("12"));
  assert.notEqual(normaliseCdbIdentity("A-12"), normaliseCdbIdentity("A12"));
});
test("deduplicate by account ID, never account number, and exclude current", () => {
  const current = { id:"current", owners:[{ id:"holder", idNumber:"001A" }] };
  const first = { id:"first", number:"same", owners:[{ id:"a", idNumber:"001a" },{ id:"b", idNumber:"001A" }] };
  const second = { ...first, id:"second" };
  const matches = multipleAccounts([current,first,first,second],current,"holder");
  assert.equal(matches.length,2); assert.equal(matches[0].matchedOwners.length,2);
  assert.deepEqual(multipleAccounts([first],current,"missing"),[]);
});
test("tax and AML classifications filter independently; unassessed is not standard", () => {
  const base = blankCdbFilters();
  const tax = filterCdbAccounts(accounts,"individual",{ ...base,tax:"high",aml:"standard" });
  assert.deepEqual(tax.map(account => account.id),["individual-sample-6"]);
  const unknown = filterCdbAccounts(accounts,"individual",{ ...base,tax:"unknown" });
  assert.deepEqual(unknown.map(account => account.id),["individual-mira","individual-sample-7"]);
  assert.ok(filterCdbAccounts(accounts,"individual",{ ...base,tax:"standard" }).every(account => account.taxHigh === false));
});
test("search includes all holders and runs over the complete result set before paging", () => {
  const base = blankCdbFilters();
  assert.equal(filterCdbAccounts(accounts,"individual",base).length,12);
  assert.equal(filterCdbAccounts(accounts,"individual",{ ...base,query:"DEMO-100012" })[0].id,"individual-sample-12");
  assert.equal(filterCdbAccounts(accounts,"joint",{ ...base,query:" demo-person-002 " }).length,1);
});
test("risk subjects retain independent holder, corporate person and authorisation scopes", () => {
  assert.deepEqual(cdbRiskSubjects(find("third-party-alex")).map(person => person.id),["authorised-jamie"]);
  assert.deepEqual(cdbRiskSubjects(find("estate-robin")).map(person => person.id),["trustee-taylor"]);
  const jointSubjects = cdbRiskSubjects(find("joint-alex-mira"));
  assert.equal(jointSubjects.length,3);
  assert.equal(jointSubjects[0].id,"joint-alex-mira");
  assert.equal(jointSubjects[0].amlRisks[0].code,"AML-MONITOR");
  assert.notEqual(jointSubjects[0].amlRisks,jointSubjects[1].amlRisks);
  assert.equal(cdbRiskSubjects(find("corporate-orchard")).length,3);
  assert.equal(cdbRiskSubjects(find("da-individual-alex")).length,2);
});
test("calendar dates validate without timezone or overflow drift", () => {
  assert.match(cdbCalendarDate("2024-02-29"), /29 Feb 2024/);
  for (const value of ["2023-02-29","2026-13-01","2026-11-12T00:00:00Z",null]) assert.equal(cdbCalendarDate(value),"Not recorded");
});
test("known account-type deep links select a type; invalid paths safely default", () => {
  assert.equal(cdbTypeFromPath("/clients/inhouse-systems/cdb/da-sub?review=1"),"da-sub");
  assert.equal(cdbTypeFromPath("/clients/inhouse-systems/cdb/joint"),"joint");
  assert.equal(cdbTypeFromPath("/clients/inhouse-systems/cdb/unknown"),"individual");
});
