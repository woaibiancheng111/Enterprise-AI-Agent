#!/usr/bin/env python3
"""Fail if the MySQL-backed cases were skipped or missing from Surefire reports."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

REQUIRED = {
    "com.shixi.DeliveryTest": ["rollbackLeaseRecoveryAndReceiptValidation"],
    "com.shixi.KnowledgeAndDirectoryTest": [
        "cachedSearchAndToolSummaryFollowCurrentAccessAndRevision",
        "orderedDeliveryAndReconciliation",
    ],
    "com.shixi.business.service.ApprovalServiceTest": ["mysqlWorkflow"],
    "com.shixi.business.service.TicketWorkflowTest": ["lifecycleAndIsolation"],
    "com.shixi.gateway.SharedConfirmationTest": ["sharedCapacityAndOneWinner"],
    "com.shixi.business.service.ApplicationIdentityMysqlTest": [
        "concurrentLeaveConfirmationsCreateOneOrder",
        "concurrentOverlappingLeaveConfirmationsCreateOneOrder",
        "concurrentReimbursementConfirmationsCreateOneOrder",
    ],
}

reports = Path("target/surefire-reports")
failures = []
for class_name, methods in REQUIRED.items():
    path = reports / f"TEST-{class_name}.xml"
    if not path.is_file():
        failures.append(f"missing report {path}")
        continue
    root = ET.parse(path).getroot()
    found = {case.attrib.get("name"): case for case in root.findall("testcase")}
    for method in methods:
        case = found.get(method)
        if case is None:
            failures.append(f"{class_name}.{method} did not run")
        elif case.find("skipped") is not None:
            failures.append(f"{class_name}.{method} was skipped")
        elif case.find("failure") is not None or case.find("error") is not None:
            failures.append(f"{class_name}.{method} failed")

if failures:
    print("MySQL integration tests must run; a skip is not a full pass:", file=sys.stderr)
    for item in failures:
        print(f"  {item}", file=sys.stderr)
    sys.exit(1)

print("MySQL integration tests ran: " + ", ".join(
    f"{cls}.{method}" for cls, methods in REQUIRED.items() for method in methods))
