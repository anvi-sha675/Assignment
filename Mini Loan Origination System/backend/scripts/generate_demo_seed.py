"""
Generates the demo-profile seed data:
  loan-core/src/main/resources/db/demo/V3__demo_data.sql   (Flyway, demo profile only)
  scripts/demo-seed.sql                                     (identical copy for manual loading)

Every EMI / FOIR value is computed here with Decimal arithmetic that mirrors EmiCalculator and
FoirCalculator (34-digit HALF_EVEN intermediates, EMI rounded HALF_UP to 2 dp), so seeded
applications are consistent with what the application itself would compute.

The business date is pinned to 2026-11-26 (override) so that the scenario customers line up:
  * Diya Iyer turns 21 tomorrow (age 20 -> rejected), Kabir Mehta turned 21 today (eligible)
  * Meera Nair is 60 (eligible), Rohan Gupta turned 61 today (rejected)
  * Ananya Reddy's review is 2 days old (not overdue), Vikram Singh's is 3 days old (overdue)
  * Sneha Joshi: FOIR exactly 50.00% (pass), Karan Malhotra: 50.0000333% (fail)
  * Ishita Banerjee: EDUCATION with a co-borrower (rejected)

Run (from backend/):  python scripts/generate_demo_seed.py
"""
import datetime as dt
import json
import os
from decimal import Decimal, getcontext, ROUND_HALF_EVEN, ROUND_HALF_UP

getcontext().prec = 34
getcontext().rounding = ROUND_HALF_EVEN

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BUSINESS_DATE = dt.date(2026, 11, 26)

RULES = {
    "PERSONAL": dict(minAmount="50000.00", maxAmount="500000.00", minTenureMonths=12, maxTenureMonths=60,
                     minMonthlyIncome="20000.00", annualInterestRate="12.000", maxFoirPercent="50.0000",
                     coBorrowerAllowed=True, minAgeYears=21, maxAgeYears=60),
    "EDUCATION": dict(minAmount="100000.00", maxAmount="1000000.00", minTenureMonths=12, maxTenureMonths=84,
                      minMonthlyIncome="15000.00", annualInterestRate="10.000", maxFoirPercent="50.0000",
                      coBorrowerAllowed=False, minAgeYears=21, maxAgeYears=60),
}
BRANCHES = {"BR001": "Mumbai Fort", "BR002": "Bengaluru Koramangala", "BR003": "New Delhi Connaught Place",
            "BR004": "Pune Shivajinagar", "BR005": "Chennai T Nagar"}
CITY = {"BR001": ("Mumbai", "Maharashtra", "400001"), "BR002": ("Bengaluru", "Karnataka", "560034"),
        "BR003": ("New Delhi", "Delhi", "110001"), "BR004": ("Pune", "Maharashtra", "411005"),
        "BR005": ("Chennai", "Tamil Nadu", "600017")}


def emi(p, rate, n):
    p, rate = Decimal(p), Decimal(rate)
    if rate == 0:
        return (p / n).quantize(Decimal("0.01"), ROUND_HALF_UP)
    r = rate / Decimal(1200)
    g = (1 + r) ** n
    return (p * r * g / (g - 1)).quantize(Decimal("0.01"), ROUND_HALF_UP)


def foir(obl, e, income):
    return ((Decimal(obl) + e) * 100 / Decimal(income)).quantize(Decimal("0.0000000001"), ROUND_HALF_UP)


def indian(v):
    v = Decimal(v).quantize(Decimal("0.01"), ROUND_HALF_UP)
    neg = v < 0
    s = f"{abs(v):.2f}"
    i, f = s.split(".")
    if len(i) > 3:
        head, tail = i[:-3], i[-3:]
        groups = []
        while len(head) > 2:
            groups.insert(0, head[-2:])
            head = head[:-2]
        if head:
            groups.insert(0, head)
        i = ",".join(groups + [tail])
    return ("-" if neg else "") + "₹ " + i + "." + f


def age(dob, on):
    return on.year - dob.year - ((on.month, on.day) < (dob.month, dob.day))


def verhoeff_check(num):
    d = [[0, 1, 2, 3, 4, 5, 6, 7, 8, 9], [1, 2, 3, 4, 0, 6, 7, 8, 9, 5], [2, 3, 4, 0, 1, 7, 8, 9, 5, 6],
         [3, 4, 0, 1, 2, 8, 9, 5, 6, 7], [4, 0, 1, 2, 3, 9, 5, 6, 7, 8], [5, 9, 8, 7, 6, 0, 4, 3, 2, 1],
         [6, 5, 9, 8, 7, 1, 0, 4, 3, 2], [7, 6, 5, 9, 8, 2, 1, 0, 4, 3], [8, 7, 6, 5, 9, 3, 2, 1, 0, 4],
         [9, 8, 7, 6, 5, 4, 3, 2, 1, 0]]
    p = [[0, 1, 2, 3, 4, 5, 6, 7, 8, 9], [1, 5, 7, 6, 2, 8, 3, 0, 9, 4], [5, 8, 0, 3, 7, 9, 6, 1, 4, 2],
         [8, 9, 1, 6, 0, 4, 3, 5, 2, 7], [9, 4, 5, 3, 1, 2, 6, 8, 7, 0], [4, 2, 8, 6, 5, 7, 3, 9, 0, 1],
         [2, 7, 9, 3, 8, 0, 6, 4, 1, 5], [7, 0, 4, 6, 9, 1, 3, 2, 5, 8]]
    inv = [0, 4, 3, 2, 1, 5, 6, 7, 8, 9]
    c = 0
    for i, ch in enumerate(reversed(num)):
        c = d[c][p[(i + 1) % 8][int(ch)]]
    return num + str(inv[c])


def q(v):
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, (int, Decimal)):
        return str(v)
    if isinstance(v, dt.datetime):
        return "'" + v.strftime("%Y-%m-%d %H:%M:%S") + ".000'"
    if isinstance(v, dt.date):
        return "'" + v.isoformat() + "'"
    return "'" + str(v).replace("\\", "\\\\").replace("'", "''") + "'"


def checks(product, amount, tenure, income, obl, cob, dob, bdate, e, f):
    r = RULES[product]
    out = []
    a = Decimal(amount)
    ok = Decimal(r["minAmount"]) <= a <= Decimal(r["maxAmount"])
    exp = f'{indian(r["minAmount"])} to {indian(r["maxAmount"])}'
    out.append(dict(ruleCode="AMOUNT_RANGE", label="Loan amount", passed=ok, expected=exp, actual=indian(a),
                    message="Requested amount is within the %s range" % product if ok else
                    f"Requested amount {indian(a)} is outside the {product} range of {exp}"))
    ok = r["minTenureMonths"] <= tenure <= r["maxTenureMonths"]
    exp = f'{r["minTenureMonths"]} to {r["maxTenureMonths"]} months'
    out.append(dict(ruleCode="TENURE_RANGE", label="Tenure", passed=ok, expected=exp, actual=f"{tenure} months",
                    message="Tenure is within the allowed range" if ok else
                    f"Tenure of {tenure} months is outside the {product} range of {exp}"))
    ok = Decimal(income) >= Decimal(r["minMonthlyIncome"])
    out.append(dict(ruleCode="MIN_INCOME", label="Minimum income", passed=ok,
                    expected="at least " + indian(r["minMonthlyIncome"]), actual=indian(income),
                    message="Monthly income meets the minimum" if ok else
                    f'Monthly income {indian(income)} is below the {product} minimum of {indian(r["minMonthlyIncome"])}'))
    yrs = age(dob, bdate)
    ok = r["minAgeYears"] <= yrs <= r["maxAgeYears"]
    exp = f'{r["minAgeYears"]} to {r["maxAgeYears"]} years'
    out.append(dict(ruleCode="AGE_RANGE", label="Applicant age", passed=ok, expected=exp, actual=f"{yrs} years",
                    message="Applicant age is within the allowed range" if ok else
                    f"Applicant age {yrs} years (on {bdate.isoformat()}) is outside the allowed range of {exp}"))
    mx = Decimal(r["maxFoirPercent"])
    ok = f <= mx
    two = f.quantize(Decimal("0.01"), ROUND_HALF_UP)
    actual = (f"{f.quantize(Decimal('0.0000001'), ROUND_HALF_UP).normalize()}%" if (two <= mx) != ok else f"{two}%")
    out.append(dict(ruleCode="FOIR_LIMIT", label="FOIR", passed=ok, expected="at most 50%", actual=actual,
                    message="FOIR is within the limit" if ok else
                    f"FOIR {actual} exceeds the maximum of 50% (obligations {indian(obl)} + EMI {indian(e)} on income {indian(income)})"))
    allowed = r["coBorrowerAllowed"]
    ok = allowed or not cob
    out.append(dict(ruleCode="CO_BORROWER", label="Co-borrower", passed=ok,
                    expected="allowed" if allowed else "not allowed", actual="co-borrower present" if cob else "none",
                    message="Co-borrower rule satisfied" if ok else f"Co-borrower not allowed for {product}"))
    return out


customers = []
apps = []
history = []
disbursements = []
core_rows = []
documents = []
seq = {}


def customer(name, dob, mobile, branch, pan, email=None, line1=None):
    cid = len(customers) + 1
    city, state, pin = CITY[branch]
    aadhaar = verhoeff_check(f"{4 + cid % 5}{cid:03d}{mobile[-7:]}")
    customers.append(dict(id=cid, code=f"C-{cid:06d}", name=name, dob=dob, mobile=mobile, email=email,
                          line1=line1 or f"{10 + cid}, {['Lotus Residency', 'Palm Grove', 'Shanti Nagar', 'Green Park', 'Lake View'][cid % 5]}",
                          city=city, state=state, pin=pin, pan=pan, aadhaar=aadhaar,
                          created=dt.datetime.combine(BUSINESS_DATE - dt.timedelta(days=40 - cid), dt.time(10, 5 + cid))))
    return cid


def app(cid, product, branch, amount, tenure, income, obl, status, created, created_by="LO.ANITA",
        submitted=None, decided=None, reviewer=None, review_reason=None, credit_at=None, credit_by=None,
        credit_reason=None, disbursed=None, rejection_stage=None, cob=None, exit_at=None, disb_by="DO.KAVYA"):
    c = customers[cid - 1]
    aid = len(apps) + 1
    key = f"{'PL' if product == 'PERSONAL' else 'EL'}/{branch}/{created.year}"
    seq[key] = seq.get(key, 0) + 1
    number = f"{key}/{seq[key]:06d}"
    rec = dict(id=aid, number=number, cid=cid, product=product, branch=branch, amount=Decimal(amount), tenure=tenure,
               income=Decimal(income), obl=Decimal(obl), cob=cob, status=status, created=created, created_by=created_by,
               submitted=submitted, decided=decided, reviewer=reviewer, review_reason=review_reason, credit_at=credit_at,
               credit_by=credit_by, credit_reason=credit_reason, rejection_stage=rejection_stage, approved=None,
               rate=None, emi=None, foir=None, eligible=None, reasons=None, snapshot=None)
    history.append((aid, "CREATE", None, "DRAFT", created_by, created, "Draft created (demo seed)"))
    if submitted:
        r = RULES[product]
        e = emi(amount, r["annualInterestRate"], tenure)
        f = foir(obl, e, income)
        bdate = submitted.date()
        ch = checks(product, amount, tenure, income, obl, cob is not None, c["dob"], bdate, e, f)
        eligible = all(x["passed"] for x in ch)
        rec.update(rate=Decimal(r["annualInterestRate"]), emi=e, foir=f.quantize(Decimal("0.0001"), ROUND_HALF_UP),
                   eligible=eligible)
        rec["reasons"] = json.dumps([dict(ruleCode=x["ruleCode"], message=x["message"], expected=x["expected"],
                                          actual=x["actual"]) for x in ch if not x["passed"]], ensure_ascii=False)
        rules = dict(product=product, versionNo=1, effectiveFrom="2000-01-01T00:00:00", changedBy="SYSTEM",
                     changedAt="2026-11-01T09:00:00", changeReason="Initial defaults from los.yml", **r)
        rec["snapshot"] = json.dumps(dict(
            rules=rules,
            inputs=dict(requestedAmount=str(Decimal(amount).quantize(Decimal("0.01"))), tenureMonths=tenure,
                        monthlyIncome=str(Decimal(income).quantize(Decimal("0.01"))),
                        existingMonthlyObligations=str(Decimal(obl).quantize(Decimal("0.01"))),
                        hasCoBorrower=cob is not None, dateOfBirth=c["dob"].isoformat(), ageYears=age(c["dob"], bdate)),
            result=dict(emi=str(e), foirPercentFullPrecision=str(f), eligible=eligible, checks=ch),
            businessDate=bdate.isoformat()), ensure_ascii=False)
        new = "UNDER_REVIEW" if eligible else "REJECTED"
        remark = (f"Eligible; moved to UNDER_REVIEW. EMI {indian(e)}" if eligible else
                  "Ineligible; rejected at submission. Failed rules: " + "; ".join(
                      x["ruleCode"] for x in ch if not x["passed"]))
        history.append((aid, "SUBMIT", "DRAFT", new, created_by, submitted, remark))
        if not eligible:
            rec["rejection_stage"] = "SUBMISSION"
            rec["decided"] = submitted
    if reviewer and decided:
        if status == "REJECTED" and rejection_stage == "UNDER_REVIEW":
            history.append((aid, "REVIEW_REJECT", "UNDER_REVIEW", "REJECTED", reviewer, decided,
                            "Rejected by reviewer: " + review_reason))
        else:
            rec["approved"] = rec["amount"]
            history.append((aid, "REVIEW_APPROVE", "UNDER_REVIEW", "APPROVED", reviewer, decided,
                            f"Approved for {indian(amount)} over {tenure} months; moved to CREDIT APPROVAL"))
    if status == "REJECTED" and rejection_stage == "CREDIT_APPROVAL":
        history.append((aid, "CREDIT_REJECT", "APPROVED", "REJECTED", credit_by, credit_at,
                        "Rejected at credit approval: " + credit_reason))
        rec["credit_at"] = None
        rec["credit_by"] = None
        rec["decided"] = credit_at
    if credit_at and rejection_stage != "CREDIT_APPROVAL":
        history.append((aid, "CREDIT_APPROVE", "APPROVED", "APPROVED", credit_by, credit_at,
                        "Credit approval submitted; Application Form generated"))
        documents.append(dict(aid=aid, number=number, at=credit_at, by=credit_by))
    if disbursed:
        ref = f"DSB-{disbursed.strftime('%Y%m%d')}-{branch}-{['K7QX2M', 'R4TB9P', 'M2ZC5H', 'W6NJ3D', 'H8LV4Q', 'P3SF7K', 'T5YG2B', 'Z9DE6R', 'C4HM8W', 'J7PA3N', 'N2KR5X', 'F6WT9L', 'B3QU7E', 'G5XZ2V'][aid % 14]}"
        disbursements.append(dict(aid=aid, ref=ref, amount=rec["amount"], branch=branch, at=disbursed, by=disb_by))
        history.append((aid, "DISBURSE", "APPROVED", "DISBURSED", disb_by, disbursed,
                        f"Disbursed {indian(rec['amount'])} with reference {ref}"))
        if exit_at:
            history.append((aid, "CORE_PUSH_CLAIM", "DISBURSED", "CORE_BANKING_PUSH", "SYSTEM:CORE_DATA_PUSH", exit_at,
                            "Claimed for push to NG_CORE_BANKING"))
            history.append((aid, "CORE_PUSH_COMPLETE", "CORE_BANKING_PUSH", "EXIT", "SYSTEM:CORE_DATA_PUSH",
                            exit_at + dt.timedelta(seconds=1), f"Pushed to NG_CORE_BANKING: {indian(rec['amount'])}, ref {ref}"))
            core_rows.append(dict(aid=aid, ref=ref, at=exit_at + dt.timedelta(seconds=1)))
    apps.append(rec)
    return aid


def at(days_ago, h, m):
    return dt.datetime.combine(BUSINESS_DATE - dt.timedelta(days=days_ago), dt.time(h, m))


# --- scenario customers -------------------------------------------------------------
aarav = customer("Aarav Sharma", dt.date(1990, 5, 14), "9876500010", "BR001", "ABCPS1234K", "aarav.sharma@example.in")
diya = customer("Diya Iyer", dt.date(2005, 11, 27), "9876500021", "BR002", "BQRPI5521L")
kabir = customer("Kabir Mehta", dt.date(2005, 11, 26), "9876500032", "BR003", "CKMPM3310D")
meera = customer("Meera Nair", dt.date(1966, 11, 27), "9876500043", "BR005", "DMNPN7742F")
rohan = customer("Rohan Gupta", dt.date(1965, 11, 26), "9876500054", "BR004", "ERGPG9081H")
ananya = customer("Ananya Reddy", dt.date(1994, 2, 11), "9876500065", "BR002", "FARPR2290J", "ananya.r@example.in")
vikram = customer("Vikram Singh", dt.date(1988, 8, 30), "9876500076", "BR003", "GVSPS6613M")
priya = customer("Priya Kulkarni", dt.date(1991, 12, 5), "9876500087", "BR004", "HPKPK4471N")
arjun = customer("Arjun Patel", dt.date(1985, 3, 19), "9876500098", "BR001", "JAPPP8820Q")
sneha = customer("Sneha Joshi", dt.date(1993, 7, 7), "9876500109", "BR001", "KSJPJ1156R")
karan = customer("Karan Malhotra", dt.date(1989, 10, 21), "9876500110", "BR003", "LKMPM7734T")
ishita = customer("Ishita Banerjee", dt.date(1999, 1, 25), "9876500121", "BR002", "MIBPB3398U")
rahul = customer("Rahul Verma", dt.date(1992, 4, 16), "9876500132", "BR005", "NRVPV5562W")
neha = customer("Neha Kapoor", dt.date(1987, 6, 2), "9876500143", "BR001", "PNKPK2207X")

app(aarav, "PERSONAL", "BR001", "300000", 36, "85000", "12000", "UNDER_REVIEW", at(2, 11, 10),
    submitted=at(1, 15, 42))
app(diya, "PERSONAL", "BR002", "150000", 24, "40000", "0", "DRAFT", at(1, 10, 20), created_by="LO.RAVI")
app(kabir, "PERSONAL", "BR003", "100000", 12, "35000", "2000", "DRAFT", at(1, 12, 5))
app(meera, "PERSONAL", "BR005", "200000", 24, "60000", "5000", "DRAFT", at(1, 14, 30))
app(rohan, "PERSONAL", "BR004", "120000", 18, "55000", "3000", "DRAFT", at(1, 16, 0), created_by="LO.RAVI")
app(ananya, "EDUCATION", "BR002", "450000", 60, "48000", "4000", "UNDER_REVIEW", at(3, 10, 0),
    created_by="LO.RAVI", submitted=at(2, 11, 30))
app(vikram, "PERSONAL", "BR003", "250000", 36, "70000", "9000", "UNDER_REVIEW", at(4, 9, 45),
    submitted=at(3, 16, 20))
app(priya, "PERSONAL", "BR004", "180000", 24, "52000", "6000", "APPROVED", at(6, 10, 0),
    submitted=at(5, 11, 0), decided=at(4, 15, 0), reviewer="RV.MEERA")
app(arjun, "EDUCATION", "BR001", "600000", 72, "90000", "15000", "APPROVED", at(7, 9, 30),
    submitted=at(6, 10, 15), decided=at(3, 12, 40), reviewer="RV.SANJAY")
app(sneha, "PERSONAL", "BR001", "100000", 12, "30000", "6115.12", "DRAFT", at(0, 9, 15))
app(karan, "PERSONAL", "BR003", "100000", 12, "30000", "6115.13", "DRAFT", at(0, 9, 25))
app(ishita, "EDUCATION", "BR002", "300000", 60, "25000", "0", "DRAFT", at(0, 9, 40), created_by="LO.RAVI",
    cob=("Subrata Banerjee", "FATHER"))
app(rahul, "PERSONAL", "BR005", "400000", 24, "30000", "8000", "REJECTED", at(17, 11, 0), submitted=at(16, 12, 0))
app(neha, "PERSONAL", "BR001", "250000", 36, "95000", "10000", "DISBURSED", at(9, 10, 0), submitted=at(8, 10, 30),
    decided=at(6, 11, 0), reviewer="RV.MEERA", credit_at=at(5, 15, 0), credit_by="CO.FARHAN", disbursed=at(1, 11, 20))

# --- history for reports, trend and funnel -------------------------------------------
history_people = [
    ("Rakesh Agarwal", dt.date(1983, 9, 12), "9811100015", "BR001", "QRAPA1001A"),
    ("Pooja Sinha", dt.date(1995, 3, 3), "9811100026", "BR002", "QPSPS1002B"),
    ("Imran Shaikh", dt.date(1986, 12, 19), "9811100037", "BR003", "QISPS1003C"),
    ("Lakshmi Narayanan", dt.date(1979, 7, 28), "9811100048", "BR005", "QLNPN1004D"),
    ("Siddharth Rao", dt.date(1990, 1, 9), "9811100059", "BR004", "QSRPR1005E"),
    ("Fatima Khan", dt.date(1997, 5, 22), "9811100060", "BR001", "QFKPK1006F"),
    ("Gaurav Chauhan", dt.date(1984, 11, 2), "9811100071", "BR003", "QGCPC1007G"),
    ("Nandini Das", dt.date(1993, 8, 14), "9811100082", "BR002", "QNDPD1008H"),
]
ids = [customer(*p) for p in history_people]
plans = [
    (ids[0], "PERSONAL", "BR001", "350000", 36, "110000", "15000", 28),
    (ids[1], "EDUCATION", "BR002", "500000", 60, "65000", "5000", 25),
    (ids[2], "PERSONAL", "BR003", "150000", 24, "48000", "4000", 22),
    (ids[3], "PERSONAL", "BR005", "275000", 48, "80000", "9000", 19),
    (ids[4], "EDUCATION", "BR004", "800000", 84, "120000", "12000", 16),
    (ids[5], "PERSONAL", "BR001", "90000", 12, "42000", "3000", 13),
    (ids[6], "PERSONAL", "BR003", "425000", 60, "130000", "20000", 10),
    (ids[7], "EDUCATION", "BR002", "350000", 48, "56000", "6000", 7),
    (ids[0], "EDUCATION", "BR001", "300000", 36, "110000", "15000", 4),
]
for cid, product, br, amt, ten, inc, obl, d in plans:
    lo = "LO.ANITA" if br in ("BR001", "BR003", "BR005") else "LO.RAVI"
    app(cid, product, br, amt, ten, inc, obl, "EXIT", at(d + 6, 10, 0), created_by=lo, submitted=at(d + 5, 11, 0),
        decided=at(d + 3, 12, 0), reviewer="RV.MEERA" if d % 2 else "RV.SANJAY", credit_at=at(d + 1, 15, 30),
        credit_by="CO.FARHAN", disbursed=at(d, 11, 0), exit_at=at(d, 11, 0) + dt.timedelta(seconds=20))

# reviewer rejection and credit rejection (rejection-reason chart, R5, R6)
app(ids[1], "PERSONAL", "BR002", "200000", 36, "65000", "26000", "REJECTED", at(40, 10, 0), created_by="LO.RAVI",
    submitted=at(39, 11, 0))
app(ids[5], "EDUCATION", "BR001", "250000", 48, "42000", "2000", "REJECTED", at(20, 10, 0), submitted=at(19, 10, 30),
    decided=at(18, 15, 0), reviewer="RV.SANJAY", rejection_stage="UNDER_REVIEW",
    review_reason="Course admission letter could not be verified with the institute")
app(ids[6], "EDUCATION", "BR003", "700000", 72, "130000", "20000", "REJECTED", at(15, 10, 0), submitted=at(14, 10, 0),
    decided=at(12, 11, 0), reviewer="RV.MEERA", rejection_stage="CREDIT_APPROVAL", credit_by="CO.FARHAN",
    credit_at=at(11, 16, 0), credit_reason="Collateral valuation below policy for the requested amount")

for a in apps:
    if a["eligible"] is False:
        assert a["status"] == "REJECTED", a["number"]
    if a["eligible"] is True and a["status"] == "REJECTED":
        assert a["rejection_stage"] in ("UNDER_REVIEW", "CREDIT_APPROVAL"), a["number"]

# --- SQL ---------------------------------------------------------------------------------
out = ["-- =====================================================================",
       "-- Sanchay LOS - DEMO PROFILE seed data (generated by scripts/generate_demo_seed.py).",
       "-- Do not edit by hand. Applied by Flyway only when LOS_PROFILE=demo.",
       "-- Business date is pinned to " + BUSINESS_DATE.isoformat() + " (override) so the scenarios line up.",
       "-- Aadhaar numbers are synthetic (valid check digit); only the last 4 digits are stored here.",
       "-- =====================================================================", ""]
out.append(f"UPDATE system_parameter SET param_value = '{BUSINESS_DATE.isoformat()}', updated_by = 'SYSTEM', "
           f"updated_at = '{BUSINESS_DATE.isoformat()} 08:00:00' WHERE param_key = 'BUSINESS_DATE';")
out.append("")
for c in customers:
    out.append("INSERT INTO customer (customer_id, customer_code, full_name, date_of_birth, mobile, email, address_line1, "
               "address_line2, city, state, pin_code, pan, aadhaar_last4, kyc_status, created_at, created_by, version) VALUES ("
               + ", ".join(q(v) for v in [c["id"], c["code"], c["name"], c["dob"], c["mobile"], c["email"], c["line1"], None,
                                          c["city"], c["state"], c["pin"], c["pan"], c["aadhaar"][-4:], "VERIFIED",
                                          c["created"], "LO.ANITA", 0]) + ");")
out.append(f"UPDATE sequence_counter SET next_value = {len(customers) + 1} WHERE seq_name = 'CUSTOMER';")
out.append("")
for a in apps:
    cob_name, cob_rel = (a["cob"] if a["cob"] else (None, None))
    cols = ["application_id", "application_number", "customer_id", "product", "branch_code", "branch_name",
            "requested_amount", "tenure_months", "monthly_income", "existing_monthly_obligations", "co_borrower_name",
            "co_borrower_relation", "annual_interest_rate", "proposed_emi", "foir_percentage", "eligible",
            "eligibility_reasons", "rule_snapshot", "status", "rejection_stage", "created_at", "created_by", "submitted_at",
            "submitted_by", "decided_at", "reviewer_code", "decision_reason", "credit_approved_by", "credit_approved_at",
            "credit_decision_reason", "approved_amount", "version"]
    vals = [a["id"], a["number"], a["cid"], a["product"], a["branch"], BRANCHES[a["branch"]], a["amount"], a["tenure"],
            a["income"], a["obl"], cob_name, cob_rel, a["rate"], a["emi"], a["foir"], a["eligible"], a["reasons"],
            a["snapshot"], a["status"], a["rejection_stage"], a["created"], a["created_by"], a["submitted"],
            a["created_by"] if a["submitted"] else None, a["decided"], a["reviewer"],
            a["review_reason"] if a["rejection_stage"] == "UNDER_REVIEW" else None,
            a["credit_by"], a["credit_at"], a["credit_reason"], a["approved"], 3 if a["submitted"] else 0]
    out.append("INSERT INTO loan_application (" + ", ".join(cols) + ") VALUES (" + ", ".join(q(v) for v in vals) + ");")
out.append("")
for k, v in sorted(seq.items()):
    out.append(f"INSERT INTO sequence_counter (seq_name, next_value) VALUES ('{k}', {v + 1});")
out.append("")
for d in documents:
    fname = "application-form-" + d["number"].replace("/", "-") + ".pdf"
    out.append("INSERT INTO application_document (application_id, doc_type, file_name, storage_path, content_type, "
               "size_bytes, sha256, created_at, created_by) VALUES (" + ", ".join(q(v) for v in [
                   d["aid"], "APPLICATION_FORM", fname, "./data/documents/" + fname, "application/pdf", 1,
                   "0" * 64, d["at"], d["by"]]) + ");")
out.append("-- (seeded form rows point at files that do not exist yet; the PDF is regenerated from the data on first download)")
out.append("")
for d in disbursements:
    out.append("INSERT INTO disbursement (application_id, reference, amount, branch_code, disbursed_at, disbursed_by) VALUES ("
               + ", ".join(q(v) for v in [d["aid"], d["ref"], d["amount"], d["branch"], d["at"], d["by"]]) + ");")
out.append("")
for r in core_rows:
    a = apps[r["aid"] - 1]
    c = customers[a["cid"] - 1]
    addr = f'{c["line1"]}, {c["city"]}, {c["state"]} - {c["pin"]}'
    kyc = f'PAN XXXXXX{c["pan"][-4:]} | AADHAAR XXXX XXXX {c["aadhaar"][-4:]}'
    d = next(x for x in disbursements if x["aid"] == r["aid"])
    out.append("INSERT INTO ng_core_banking (customer_id, customer_code, application_id, application_number, customer_name, "
               "address, date_of_birth, kyc_details, approved_amount, disbursed_amount, disbursed_date, "
               "disbursement_reference, pushed_at) VALUES (" + ", ".join(q(v) for v in [
                   c["id"], c["code"], a["id"], a["number"], c["name"], addr, c["dob"], kyc, a["amount"], d["amount"],
                   d["at"].date(), d["ref"], r["at"]]) + ");")
out.append("")
for h in history:
    out.append("INSERT INTO application_history (application_id, action, old_status, new_status, performed_by, "
               "performed_at, remarks) VALUES (" + ", ".join(q(v) for v in h) + ");")
sql = "\n".join(out) + "\n"

demo_dir = os.path.join(ROOT, "loan-core", "src", "main", "resources", "db", "demo")
os.makedirs(demo_dir, exist_ok=True)
for path in (os.path.join(demo_dir, "V3__demo_data.sql"), os.path.join(ROOT, "scripts", "demo-seed.sql")):
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(sql)
print(f"{len(customers)} customers, {len(apps)} applications, {len(disbursements)} disbursements, "
      f"{len(core_rows)} core rows, {len(history)} history rows")
for a in apps[:14]:
    print(a["number"], a["status"], a["emi"], a["foir"], a["eligible"])
