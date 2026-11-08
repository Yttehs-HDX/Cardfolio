# Independent review: interaction changes

A separate reviewer read the changes and test fixtures without operating the device. The reviewer found and reported two pre-existing interaction risks: returning from a modified card or account editor discarded its draft, and a reorder could remain blocked when Room combined an update with a card addition or deletion. This change adds draft confirmation and tests two callback/data-update orderings. Review of the revised code did not identify a new confirmed Critical or High data-loss issue, but this is a limited static review, not proof of complete accessibility or device safety.

Remaining concerns:

- **High, existing backup work:** portable restoration remains disabled and its previously documented path identity risks remain unresolved. This interaction change does not address them.
- **Medium:** card saving across Activity recreation is not verified; a composable-local saving indicator may be reset by recreation.
- **Medium:** reorder tests use synthetic callbacks and do not prove all concurrent Room Flow and persistence interleavings; transient stale display remains possible.
- **Medium:** full real-screen TalkBack, edge Back and predictive animation behavior is unverified. Component semantics tests do not replace assistive-technology use.
- **Medium:** the complete instrumentation suite was not executed against the populated phone test app; some tests use its persistent database and preferences.
- **Low:** long profile names can still be ellipsized, and some intermediate-scale screenshots are incomplete. Device landscape and emulator screenshots remain outstanding.

The reviewer examined the new targeted tests and found that they use synthetic or in-memory fixtures. The reviewer did not execute them; their PJF110 outputs are linked from the [verification record](touch-refinement.md).
