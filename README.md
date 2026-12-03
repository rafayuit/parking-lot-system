# Parking Lot System

A Java application with an animated local browser dashboard for a parking attendant. Register a car or bike, issue a numbered ticket, check the live parking map and collect the parking fee at exit. Active tickets survive a restart.

**UIT University · Object-Oriented Programming (Java) · Semester 2 project**

## Run the project

### Run a copy downloaded from GitHub

1. Download and extract the repository, or clone it with Git.
2. Install a JDK 11 or newer and use Apache NetBeans with Java SE and Ant support.
3. In NetBeans, choose **File > Open Project** and select the folder containing `build.xml`.
4. Right-click **Parking Lot System > Build**, then right-click **Run**.
5. The dashboard opens at `http://127.0.0.1:8080`. Sign in with `attendant` / `Park@12345`.

The repository contains Java source, the HTML/CSS/JavaScript interface, tests and shared NetBeans project configuration. Build outputs, the optional Windows executable and local `data` records are excluded. The application creates a fresh local data folder on first run. After building, `Run-Parking-Lot.cmd` can start the generated JAR on Windows.

### Run the packaged ZIP

Extract the entire ZIP before starting. Keep the project in a folder where you can save files.

| Environment | How to start |
| --- | --- |
| Windows | Open the extracted `ParkingLotSystem` folder and double-click `Open-Parking-Dashboard.exe` or `Run-Parking-Lot.cmd`. Java 11 or newer is required. |
| Apache NetBeans | With Java SE and Ant support enabled, choose **File → Open Project** and select the folder containing `build.xml`. Right-click **Parking Lot System → Run**. The browser opens automatically at `http://127.0.0.1:8080`. Use a JDK of version 11 or newer. |
| Terminal | From the project folder, run `java -jar dist/ParkingLotSystem.jar` with Java 11 or newer, then open `http://127.0.0.1:8080`. |

The ZIP includes the compiled JAR and all Java source files. If you edit the source, choose **Build** in NetBeans to update the JAR used by the launcher.

Close an existing instance before running from NetBeans. Stop the running project in NetBeans to stop its server. For the optional Windows shortcut, close its small status window. The web interface runs locally and uses the JDK's built-in HTTP server.

## Browser dashboard

The sidebar opens separate views. The same menu is available as a horizontal navigation row on smaller screens. Each view has its own URL fragment, so reload and browser Back/Forward return to the selected view.

| Menu option | Contents |
| --- | --- |
| Overview | Available/occupied counts, occupancy and the parking slot map |
| Active vehicles | Search, live parking time, hourly fees and ticket checkout |
| CCTV simulation | Camera views, arrival simulation, replay and departure controls |
| Earnings | Today's collections, active fees, all-time collection and daily payment history |
| Parking rates | Car/bike hourly charges and examples |

Vehicle entry is available from the page header. Its ticket dialog displays the ticket and a Done button. In Active vehicles, each row has separate **View ticket** and **Release** buttons. Release opens a dedicated checkout dialog. Tick **Payment received. Release this vehicle.** and then choose **Confirm payment & release vehicle** to start checkout. **Keep vehicle parked** cancels the release.

### Attendant sign in

Open the dashboard and sign in with the included demonstration account.

| Field | Value |
| --- | --- |
| Attendant ID | `attendant` |
| Password | `Park@12345` |

The Java server checks the credentials before returning parking records or accepting entry and checkout requests. **Sign out** ends the browser session and returns to the login page. Reloading a signed-in page retains the session. A server restart requires signing in again.

On first startup, `AttendantAuth.java` creates `data/attendant.properties` with the attendant ID, a random salt and a PBKDF2 password hash. The ZIP starts with this demonstration account when extracted into a fresh folder. The account file and active tickets stay in the local data folder.

Click **Vehicle entry**, choose the type and enter a plate to issue a ticket. The map shows all 12 spaces, with animated car and bike shapes for occupied spaces. Clicking a vehicle opens its ticket. The **Active vehicles** table supports live search by plate or ticket.

Review the current fee using **View ticket**. To check out the vehicle, choose its separate **Release** button, confirm receipt of payment in the checkbox and press **Confirm payment & release vehicle**. The CCTV view shows the vehicle backing out of its space and driving through the exit gate. The space displays **LEAVING** during the animation, then changes to **FREE**, and the payment receipt appears. Closing a ticket or cancelling a release leaves the vehicle parked. The dashboard refreshes every five seconds and shows an offline message if the server stops.

Choose **Parking rates** to review billing. The interface supports small screens and respects reduced-motion preferences. It uses local HTML, CSS and JavaScript files in `web`, served by `src/parking/WebApp.java`. NetBeans copies these resources into the compiled JAR during the build.

The Windows executable provides a shortcut to start Java and open the browser. Its source is in `launcher/ParkingLauncher.cs`. The parking operations, OOP model, billing, storage and web server are implemented in Java.

## Live parking time and earnings

The **Active vehicles** table shows each vehicle's entry time, elapsed hours/minutes/seconds, hourly rate, billable hours and current fee. The timer updates every second using the Java server's clock. Fees increase when the next started hour begins. The open ticket dialog updates its elapsed time and current fee too.

The **Parking earnings** panel includes the following records.

| Display | Meaning |
| --- | --- |
| Collected today | Sum of confirmed checkout payments dated today in Asia/Karachi |
| Active parking fees | Current amount due for vehicles still parked |
| Total collected | Sum of all saved checkout payments |
| Report date | Date selector for that day's collection and paid-ticket history |
| Daily collection bars | Last seven calendar days, with each bar opening its daily report |

After a confirmed checkout, the amount paid is saved together with the ticket ID, plate, vehicle type, entry time and exit time. A payment belongs to the Pakistan calendar date on which checkout occurred. A stay across midnight contributes its full payment to the checkout date. Confirmed amounts stay fixed in the history.

The payment history begins with this version. Older active tickets load normally and contribute to collections when they check out. Completed checkouts from earlier versions have no saved payment history to import. Simulation tickets use the same billing and payment history as regular entries.

## CCTV simulation

Choose **CCTV simulation** in the navigation menu. **CAM 01** shows the full parking lot. **CAM 02** zooms toward the entrance. These views render the parking simulation with a timestamp and gate animation.

- **Simulate car** issues a saved demo car ticket and animates its arrival through the gate into its assigned space.
- **Simulate bike** does the same for a bike, using its own vehicle shape and hourly charge.
- **Replay arrivals** replays the currently parked vehicles in sequence. It preserves their ticket numbers and saved entry times.
- Select a vehicle under **Vehicle departure** and click **Simulate exit** to open its release confirmation. Tick the payment checkbox and confirm release to animate the departure. Clicking a parked vehicle opens its read-only ticket.

Payment and ticket removal are saved when checkout succeeds. The browser holds the space's visible **LEAVING** state until its exit animation finishes. Other browser windows also animate a departure when they detect the completed checkout. Reloading during an animation shows the latest saved parking state.

New vehicles registered through **Vehicle entry** also animate on the camera view. Existing tickets load in their saved spaces when the page opens. Simulation buttons use plates beginning with `SIM-` and create active tickets in the same text file as regular entries. The interface shows when the lot is full and disables demo arrivals until a space becomes available.

## Console demonstration

The original console menu is available for the proposal's console demonstration. After building, run `java -cp dist/ParkingLotSystem.jar parking.ParkingApp` from the project folder. Close the browser server first so this process can use the saved data.

## Attendant workflow

| Menu option | What the attendant does | What the system does |
| --- | --- | --- |
| **1 · Vehicle entry** | Choose car or bike and enter the number plate. | Assigns the lowest available slot and issues a ticket with an ID, entry time and hourly rate. |
| **2 · View slot board** | Check the lot before directing a driver. | Lists every slot as free or occupied. Occupied slots show the plate, vehicle type and ticket. |
| **3 · Find ticket** | Enter the ticket ID, including `#`, or the number plate. | Shows the assigned slot, entry time, elapsed time and fee so far. A driver can use their plate if they lose the ticket. |
| **4 · Vehicle checkout** | Find the vehicle, review the quote and confirm payment with `Y`. | Displays an itemized receipt and releases the slot. Pressing Enter cancels checkout and keeps the ticket active. |
| **0 · Close console** | End the session. | Releases the data-file lock. Each completed entry and checkout has already been saved. |

### Quick demonstration

1. On a fresh copy, enter a car with plate `ABC-123`. Its ticket is `#000001` and its slot is `S01`.
2. Enter a bike with plate `BK-45`. Open the slot board to see the two occupied slots and ten free slots.
3. Close and reopen the application. Choose **Find ticket** and enter `abc123` to retrieve the car's original ticket.
4. Check out the car. Press Enter at the confirmation prompt to show that the slot stays occupied. Repeat checkout and enter `Y` to issue the receipt.
5. Register another vehicle. It receives `S01` with a new ticket number. The bike remains in `S02`.

## Capacity and billing

The lot has **12 shared slots**. Both vehicle types can use any free slot. Rates and capacity are project defaults because the proposal leaves these values open.

| Parking duration | Car | Bike |
| --- | ---: | ---: |
| Up to and including 1 hour | PKR 100 | PKR 50 |
| 1 hour and 1 second | PKR 200 | PKR 100 |
| Exactly 3 hours | PKR 300 | PKR 150 |

The system charges one hour minimum and rounds each additional partial hour up. Checkout uses the time shown on the quote. A plate can have one active ticket, and lookup ignores capitalization, spaces and hyphens. Times display in the computer's local time zone.

To change capacity, edit `CAPACITY` in `ParkingLot.java`. Rates are set by `HOURLY_RATE` in `Car.java` and `Bike.java`. Rebuild after editing. Finish active stays before reducing capacity or changing tariffs.

## How the proposal is implemented

| Requirement | Implementation |
| --- | --- |
| Encapsulation | `Vehicle` keeps the plate private. `ParkingSlot` keeps its current ticket private and controls occupancy through `occupy` and `release`. |
| Inheritance | `Car` and `Bike` extend the abstract `Vehicle` class. |
| Method overriding and polymorphism | Both subclasses override `calculateFee()` for one started hour. `ParkingTicket` holds a `Vehicle` reference. For a stay, `calculateFee(Duration)` multiplies the billable hours by the subclass's overridden fee. |
| Ticket details | `ParkingTicket` records the unique number, vehicle, slot and entry time. Its fee calculation uses the same timestamp as the checkout receipt. |
| Parking management | `ParkingLot` assigns slots, prevents duplicate active plates, locates tickets and releases slots after successful checkout. |
| Custom exception | `ParkingLot.park` throws `ParkingFullException` when every slot is occupied. `ParkingApp` catches it, displays a message and returns to the menu. |
| File handling | `ParkingLot` uses `TicketStore` to save active tickets in a UTF-8 text file and restore them at startup. |
| Console menu | `ParkingApp` handles keyboard input, the live slot board, entry tickets, quotes and payment receipts. |
| Browser dashboard | `WebApp` connects the animated dashboard to the same Java parking classes. Browser entry and checkout update the text file through `ParkingLot`. |

## Data and recovery

When run from the project folder, the application stores its records in `data/active-tickets.txt`. Version 2 holds a format header, the next ticket number, `ACTIVE` records and `PAID` records. Checkout saves the updated active tickets and payment history in one atomic file replacement. Ticket numbers continue increasing even after all vehicles leave. Version 1 files load automatically and upgrade on the next saved transaction.

Each change is written to a temporary file and then moved into place. A failed save leaves the current slot assignment intact. A second console using the same folder is blocked while the first is open. If the saved file contains invalid records, startup reports the problem and preserves the original. Back up the `data` folder with the console closed.

## Build and verify

In NetBeans, right-click the project and choose **Test**. From a terminal with a JDK 11+ and Apache Ant 1.10+ on the path, run the following from the project folder.

```sh
ant test
ant jar
ant run
```

The checks in `test/parking/ParkingLotChecks.java` use temporary folders and fixed times. They cover fee boundaries, full capacity, duplicate plates, cancellation, checkout, restart recovery, damaged records, failed writes, saved payments, repeat checkout prevention, Pakistan midnight and old-file upgrades. The first line that starts with `PASS` identifies a successful check. A failed assertion stops the build.

## Project group

| Member | Roll number | Responsibility in the proposal |
| --- | --- | --- |
| Hanzala Hussain | 23sp-100-cs | Vehicle details and parking slot availability |
| Huzaifa Khan | 23sp-097-cs | Car fees and the attendant menu |
| Abdul Rafay | 23sp-098-cs | Parking lot operations, storage and the full-lot exception |
| Saad Khan | 23sp-081-cs | Bike fees and parking tickets |

**Instructors** · Sir Farrukh Baig and Nazish Ajaz
