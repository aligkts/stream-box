import Foundation
@main struct DemandChecks {
    static func main() {
        var demand = DlnaReceiverDemand()
        precondition(!demand.shouldRun)
        demand.owners.insert(.phoneScreen)
        precondition(demand.shouldRun)
        demand.owners.insert(.carTab)
        demand.suspended = true
        precondition(!demand.shouldRun)
        demand.owners.remove(.carTab) // Mirroring navigates away from car Cast.
        precondition(!demand.shouldRun)
        demand.suspended = false // Back / Stop must preserve phone demand.
        precondition(demand.shouldRun, "phone Cast request was lost during mirroring")
        demand.suspended = true
        demand.owners.remove(.phoneScreen) // Closing phone tab while suspended must be respected.
        demand.suspended = false
        precondition(!demand.shouldRun)
        demand.suspended = true
        demand.owners.insert(.carTab) // New requests stay suspended.
        precondition(!demand.shouldRun)
        demand.suspended = false
        precondition(demand.shouldRun)
        demand.owners.remove(.carTab)
        precondition(!demand.shouldRun)
        print("PASS: 10 DLNA demand transitions, including phone ownership restoration")
    }
}
