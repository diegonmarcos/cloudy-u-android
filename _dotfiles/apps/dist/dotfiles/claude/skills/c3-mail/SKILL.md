---
name: c3-mail
description: Pack for mail work - the maddy server, the OCI Email Delivery relay and cloud-mail-intel. Load when changing mail services, DNS for mail or Cloud Mail's backends.
---
# c3-mail

- Maddy (user-comm_tools-maddy) is the mail server for mail.diegonmarcos.com. Why: declared in its build.json. Guard: its service tests.
- Outbound mail goes through the OCI Email Delivery relay declared in that build.json (`oci_relay`). Why: deliverability on the free tier. Guard: none.
- cloud-mail-intel-api (user-comm_cloud-mail-intel-api) imports its JMAP password with secrets_from; apps reach it only through the forward rules of cloudy-apps-communication-mcp (exact method and path). Why: no wildcard into the intel service. Guard: forward.test.ts.
