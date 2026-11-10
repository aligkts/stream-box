/// Screen requests survive temporary mirroring suspension. Screens may close or open while
/// suspended; restoring transport always follows the current demand, never an old snapshot.
struct DlnaReceiverDemand {
    enum Owner: Hashable { case carTab, phoneScreen, setup }
    var owners = Set<Owner>()
    var suspended = false
    var shouldRun: Bool { !suspended && !owners.isEmpty }
}
