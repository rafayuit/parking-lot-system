'use strict';
const $ = id => document.getElementById(id);
let slots = [];
let token = '';
let selected = null;
let receipt = false;
let refreshing = null;
let toastTimer;
let signedIn = false;
let payments = [];
let reportToday = '';
let serverOffset = 0;
let releaseTicket = null;
let releaseBusy = false;
let entryBusy = false;
const currency = value => 'PKR ' + value.toLocaleString('en-US');
const dateTime = value => new Date(value).toLocaleString('en-GB', {timeZone:'Asia/Karachi', day:'2-digit', month:'short', hour:'2-digit', minute:'2-digit'});
const escapeText = value => String(value).replace(/[&<>"']/g, character => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[character]));
const plateKey = value => value.toUpperCase().replace(/[ -]/g, '');

async function api(path, values) {
    const response = await fetch('/api/' + path, values ? {
        method: 'POST',
        headers: {'X-Parking-Token': token, 'Content-Type': 'application/x-www-form-urlencoded'},
        body: new URLSearchParams(values)
    } : {cache:'no-store'});
    const result = await response.json();
    if (!response.ok) {
        if (response.status === 401 && path !== 'login') showLogin();
        throw new Error(result.error || 'The parking desk could not complete this request.');
    }
    return result;
}

function toast(message) {
    clearTimeout(toastTimer);
    $('toast').textContent = message;
    $('toast').classList.add('show');
    toastTimer = setTimeout(() => $('toast').classList.remove('show'), 4000);
}

function render() {
    renderCamera();
    const visibleSlots = viewSlots();
    const active = visibleSlots.filter(slot => slot.ticket);
    const available = visibleSlots.length - active.length;
    const percent = Math.round(active.length / visibleSlots.length * 100) || 0;
    $('free').textContent = available;
    $('occupied').textContent = active.length;
    $('percent').textContent = percent + '%';
    $('nav-count').textContent = active.length;
    $('vehicle-count').textContent = active.length;
    $('occupancy-bar').style.width = percent + '%';
    const cars = active.filter(slot => slot.ticket.type === 'Car').length;
    $('mix').textContent = cars + ' cars · ' + (active.length - cars) + ' bikes parked';
    $('mini-slots').innerHTML = visibleSlots.map(slot => '<i class="' + (slot.ticket ? 'occupied' : '') + '"></i>').join('');
    ['row-top','row-bottom'].forEach((id, index) => {
        const markup = visibleSlots.slice(index * 6, index * 6 + 6).map(slot => {
            const ticket = slot.ticket;
            return '<button class="space ' + (ticket ? 'occupied' : '') + '" ' +
                (ticket && !ticket.departing ? 'data-ticket="' + ticket.id + '"' : 'disabled') +
                ' aria-label="' + escapeText(slot.label + (ticket ? ', ' + ticket.plate + ', view ticket' : ', available')) + '">' +
                '<span class="space-label">' + slot.label + '</span>' +
                (ticket ? '<div aria-hidden="true" class="car-shape ' + (ticket.type === 'Bike' ? 'bike-shape' : '') + '"></div><span class="space-plate">' +
                    escapeText(ticket.plate) + '</span>' : '<span class="free-mark">+</span><span class="space-status">Available</span>') + '</button>';
        }).join('');
        // Keep existing slots mounted while polling so arrivals animate once.
        if ($(id).innerHTML !== markup) $(id).innerHTML = markup;
    });
    renderVehicles();
    renderEarnings();
    updateLiveValues();
}

function renderVehicles() {
    const query = plateKey($('search').value.trim());
    const active = viewSlots().filter(slot => slot.ticket).map(slot => slot.ticket);
    const visible = active.filter(ticket => !query || plateKey(ticket.plate).includes(query) || ticket.id.includes(query));
    $('vehicle-list').innerHTML = visible.map(ticket => '<tr><td><strong>' + escapeText(ticket.plate) +
        '</strong><small>' + (ticket.departing ? 'Leaving the lot' : ticket.type + ' · ' + currency(ticket.rate) + '/hr') + '</small></td><td>' + ticket.id + '</td><td><span class="space-pill">' + ticket.slot +
        '</span></td><td>' + dateTime(ticket.entry) + '</td><td>' + liveCell(ticket, 'time') +
        '</td><td><strong>' + liveCell(ticket, 'fee') + '</strong><small>' + liveCell(ticket, 'hours') +
        ' charged</small></td><td><div class="vehicle-actions"><button type="button" ' + (ticket.departing ? 'disabled' : 'data-ticket="' + ticket.id + '"') +
        '>View ticket</button><button type="button" class="release-action" ' + (ticket.departing ? 'disabled' : 'data-release="' + ticket.id + '"') +
        '>Release</button></div></td></tr>').join('');
    $('empty').hidden = visible.length > 0;
    if (!visible.length) {
        $('empty').querySelector('h3').textContent = active.length ? 'No matching tickets.' : 'Your lot is ready.';
        $('empty').querySelector('p').textContent = active.length ? 'Try another number plate or ticket number.' : 'Register a vehicle to issue your first parking ticket.';
        $('empty-entry').hidden = active.length > 0;
    }
}

function refresh() {
    if (refreshing) return refreshing;
    refreshing = loadState().finally(() => { refreshing = null; });
    return refreshing;
}

async function refreshAfterChange() {
    await refreshing;
    return refresh();
}

async function loadState() {
    try {
        const result = await api('state');
        token = result.token;
        serverOffset = new Date(result.now).getTime() - Date.now();
        payments = result.payments;
        const followToday = !$('report-date').value || $('report-date').value === reportToday;
        reportToday = result.today;
        if (followToday) $('report-date').value = reportToday;
        signedIn = true;
        $('attendant-name').textContent = result.attendant;
        $('workspace').hidden = false;
        $('login-page').hidden = true;
        slots = result.slots;
        render();
        $('connection').innerHTML = '<i class="live-dot"></i> Live workspace';
        $('connection-error').hidden = true;
        $('entry-button').disabled = hasDepartures();
        cameraOnline = true;
        updateSimulationControls();
        if (selected && !receipt && $('ticket-dialog').open) {
            const current = slots.find(slot => slot.ticket && slot.ticket.id === selected.id);
            if (current) showTicket(current.ticket);
            else {
                $('ticket-dialog').close();
                toast('This ticket was checked out in another window.');
            }
        }
        if (releaseTicket && $('release-dialog').open && !releaseBusy) {
            const active = slots.find(slot => slot.ticket?.id === releaseTicket.id);
            if (!active) {
                $('release-dialog').close();
                toast('This vehicle has already been released.');
            }
        }
    } catch (error) {
        $('connection').textContent = 'Offline';
        $('connection-error').hidden = false;
        $('entry-button').disabled = true;
        cameraOnline = false;
        updateSimulationControls();
    }
}

function openEntry() {
    $('entry-form').reset();
    $('entry-error').textContent = '';
    $('entry-dialog').showModal();
    $('plate').focus();
}

function showTicket(ticket, isReceipt = false) {
    if (!isReceipt) ticket = currentTicket(ticket);
    selected = ticket;
    receipt = isReceipt;
    $('ticket-eyebrow').textContent = isReceipt ? 'PAYMENT RECEIPT' : 'ACTIVE PARKING TICKET';
    $('ticket-title').textContent = isReceipt ? 'All set. Safe travels!' : 'A space for your journey.';
    $('ticket-plate').textContent = ticket.plate;
    $('ticket-subtitle').textContent = ticket.type + '  /  ' + ticket.id;
    const details = [['Parking space', ticket.slot], ['Entry time', dateTime(ticket.entry)],
        [isReceipt ? 'Exit time' : 'Parked for', isReceipt ? dateTime(ticket.exit) : duration(ticket.entry)],
        ['Hourly rate', currency(ticket.rate) + ' / started hour'],
        ['Billable hours', ticket.hours + (ticket.hours === 1 ? ' hour' : ' hours')]];
    $('ticket-details').innerHTML = details.map(([name, value]) => '<dt>' + name + '</dt><dd>' + escapeText(value) + '</dd>').join('');
    if (!isReceipt) {
        $('ticket-details').children[5].innerHTML = liveCell(ticket, 'time');
        $('ticket-details').lastElementChild.innerHTML = liveCell(ticket, 'hours');
    }
    $('total-label').textContent = isReceipt ? 'Amount paid' : 'Current fee';
    $('ticket-fee').textContent = currency(ticket.fee);
    if (!isReceipt) $('ticket-fee').innerHTML = liveCell(ticket, 'fee');
    $('ticket-note').textContent = isReceipt ? 'Payment recorded. Space ' + ticket.slot + ' is available for the next arrival.' : 'To check out this vehicle, use Release in Active vehicles or Vehicle departure in CCTV.';
    $('receipt-close').hidden = false;
    if (!$('ticket-dialog').open) $('ticket-dialog').showModal();
}

function openRelease(ticket) {
    if (releaseBusy) return;
    releaseTicket = ticket;
    $('ticket-dialog').close();
    $('release-plate').textContent = ticket.plate;
    $('release-summary').textContent = ticket.type + ' / ' + ticket.id + ' / Space ' + ticket.slot;
    $('release-details').innerHTML = '<dt>Entry time</dt><dd>' + dateTime(ticket.entry) +
        '</dd><dt>Time parked</dt><dd>' + liveCell(ticket, 'time') +
        '</dd><dt>Hourly rate</dt><dd>' + currency(ticket.rate) + '</dd><dt>Billable hours</dt><dd>' +
        liveCell(ticket, 'hours') + '</dd>';
    $('release-fee').innerHTML = liveCell(ticket, 'fee');
    $('payment-confirmed').checked = false;
    $('payment-confirmed').disabled = false;
    $('checkout-error').textContent = '';
    $('checkout-button').disabled = true;
    $('release-dialog').showModal();
}

function duration(entry, exit = Date.now() + serverOffset) {
    const seconds = Math.max(0, Math.floor((new Date(exit).getTime() - new Date(entry).getTime()) / 1000));
    return Math.floor(seconds / 3600) + 'h ' + String(Math.floor(seconds / 60) % 60).padStart(2, '0') + 'm ' + String(seconds % 60).padStart(2, '0') + 's';
}

function currentTicket(ticket) {
    if (ticket.departing) return ticket;
    const elapsed = Math.max(0, Date.now() + serverOffset - new Date(ticket.entry).getTime());
    const hours = Math.max(1, ticket.hours, Math.ceil(elapsed / 3600000));
    return {...ticket, hours, fee: hours * ticket.rate};
}

function liveCell(ticket, kind) {
    const current = currentTicket(ticket);
    const values = {time:duration(ticket.entry, ticket.departing ? ticket.exit : Date.now() + serverOffset),
        fee:currency(current.fee), hours:current.hours + (current.hours === 1 ? ' hour' : ' hours')};
    return '<span' + (ticket.departing ? '' : ' data-live-' + kind + '="' + ticket.id + '"') + '>' + values[kind] + '</span>';
}

function updateLiveValues() {
    if (!signedIn) return;
    const active = slots.filter(slot => slot.ticket).map(slot => currentTicket(slot.ticket));
    for (const ticket of active) {
        document.querySelectorAll('[data-live-time="' + ticket.id + '"]').forEach(node => { node.textContent = duration(ticket.entry); });
        document.querySelectorAll('[data-live-fee="' + ticket.id + '"]').forEach(node => { node.textContent = currency(ticket.fee); });
        document.querySelectorAll('[data-live-hours="' + ticket.id + '"]').forEach(node => {
            node.textContent = ticket.hours + (ticket.hours === 1 ? ' hour' : ' hours');
        });
    }
    $('active-income').textContent = currency(active.reduce((sum, ticket) => sum + ticket.fee, 0));
}

function renderEarnings() {
    const total = records => records.reduce((sum, payment) => sum + payment.amount, 0);
    const today = payments.filter(payment => payment.date === reportToday);
    const day = $('report-date').value || reportToday;
    const chosen = payments.filter(payment => payment.date === day).sort((a, b) => b.exit.localeCompare(a.exit));
    $('today-income').textContent = currency(total(today));
    $('today-payments').textContent = today.length + ' paid checkouts';
    $('all-income').textContent = currency(total(payments));
    $('all-payments').textContent = payments.length + ' paid checkouts';
    $('selected-income').textContent = currency(total(chosen));
    $('selected-count').textContent = chosen.length + ' paid checkouts';
    $('selected-day-label').textContent = new Date(day + 'T00:00:00Z').toLocaleDateString('en-GB', {timeZone:'UTC', day:'2-digit', month:'long', year:'numeric'});
    $('payments-empty').hidden = chosen.length > 0;
    $('payments-list').innerHTML = chosen.map(payment => '<tr><td>' + payment.id + '</td><td><strong>' + escapeText(payment.plate) +
        '</strong><small>' + payment.type + '</small></td><td>' + duration(payment.entry, payment.exit) +
        '</td><td>' + dateTime(payment.exit) + '</td><td><strong>' + currency(payment.amount) + '</strong></td></tr>').join('');
    const days = [];
    for (let offset = 6; offset >= 0; offset--) {
        const date = new Date(reportToday + 'T00:00:00Z');
        date.setUTCDate(date.getUTCDate() - offset);
        const key = date.toISOString().slice(0, 10);
        days.push({date:key, label:date.toLocaleDateString('en-GB', {timeZone:'UTC', day:'2-digit', month:'short'}), amount:total(payments.filter(payment => payment.date === key))});
    }
    const maximum = Math.max(1, ...days.map(item => item.amount));
    $('daily-bars').innerHTML = days.map(item => '<button class="daily-bar" data-report-day="' + item.date +
        '" aria-pressed="' + (day === item.date) + '" aria-label="' + item.label + ', ' + currency(item.amount) +
        '"><strong>' + currency(item.amount) + '</strong><span><i style="height:' + Math.max(2, item.amount / maximum * 100) + '%"></i></span><small>' + item.label + '</small></button>').join('');
}

$('date').textContent = new Date().toLocaleDateString('en-GB', {weekday:'short', day:'2-digit', month:'short', year:'numeric'});
$('entry-button').addEventListener('click', openEntry);
$('empty-entry').addEventListener('click', openEntry);
$('receipt-close').addEventListener('click', () => $('ticket-dialog').close());
document.querySelectorAll('[data-close]').forEach(button => button.addEventListener('click', () => button.closest('dialog').close()));
$('search').addEventListener('input', renderVehicles);
document.addEventListener('click', event => {
    const release = event.target.closest('[data-release]');
    if (release) {
        const active = slots.find(slot => slot.ticket?.id === release.dataset.release);
        if (active) openRelease(active.ticket);
        return;
    }
    const button = event.target.closest('[data-ticket]');
    if (!button) return;
    const slot = slots.find(slot => slot.ticket && slot.ticket.id === button.dataset.ticket);
    if (slot) showTicket(slot.ticket);
});
$('entry-form').addEventListener('submit', async event => {
    event.preventDefault();
    if (entryBusy) return;
    entryBusy = true;
    $('register-button').disabled = true;
    $('entry-error').textContent = '';
    try {
        const ticket = await api('entry', Object.fromEntries(new FormData(event.target)));
        $('entry-dialog').close();
        await refreshAfterChange();
        showTicket(ticket);
        toast('Ticket issued. Direct your driver to ' + ticket.slot + '.');
    } catch (error) {
        $('entry-error').textContent = error.message;
    } finally {
        entryBusy = false;
        $('register-button').disabled = false;
    }
});
$('checkout-button').addEventListener('click', async () => {
    if (!releaseTicket || releaseBusy || !$('payment-confirmed').checked || !$('release-dialog').open) return;
    const ticketToRelease = releaseTicket;
    releaseBusy = true;
    $('payment-confirmed').disabled = true;
    $('release-dialog').querySelectorAll('[data-close]').forEach(button => { button.disabled = true; });
    $('checkout-button').disabled = true;
    try {
        const paid = await api('checkout', {id:ticketToRelease.id});
        receipt = true;
        $('release-dialog').close();
        releaseTicket = null;
        navigateTo('cctv');
        await refreshAfterChange();
        const departing = cameraVehicles.get(paid.id);
        toast('Payment confirmed. ' + paid.type + ' is leaving ' + paid.slot + '.');
        if (departing) await departing.departure;
        if (signedIn) {
            showTicket(paid, true);
            toast('Vehicle exited. Space ' + paid.slot + ' is now free.');
        }
    } catch (error) {
        $('checkout-error').textContent = error.message;
    } finally {
        releaseBusy = false;
        $('payment-confirmed').disabled = false;
        $('release-dialog').querySelectorAll('[data-close]').forEach(button => { button.disabled = false; });
        $('checkout-button').disabled = !$('payment-confirmed').checked || !releaseTicket;
    }
});
// Camera vehicles are keyed by ticket so polling preserves in-progress animations.
const cameraVehicles = new Map();
let cameraInitialized = false;
let cameraOnline = false;
let simulationBusy = false;
let animationQueue = Promise.resolve();
let replaying = false;
let cameraRevision = 0;
const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');

function hasDepartures() {
    return [...cameraVehicles.values()].some(vehicle => vehicle.departing);
}

function viewSlots() {
    return slots.map(slot => {
        const departing = [...cameraVehicles.values()].find(vehicle => vehicle.departing && vehicle.ticket.slot === slot.label);
        if (!slot.ticket && departing) return {...slot, ticket:{...departing.ticket, departing:true}};
        return slot;
    });
}

function cameraPosition(index) {
    return {x: 16 + (index % 6) * 14.6, y: index < 6 ? 25 : 75, angle: index < 6 ? 0 : 180};
}

function cameraVehicle(ticket, position) {
    const button = document.createElement('button');
    button.className = 'camera-vehicle ' + (ticket.type === 'Bike' ? 'camera-bike' : 'camera-car');
    button.dataset.ticket = ticket.id;
    button.setAttribute('aria-label', ticket.type + ' ' + ticket.plate + ', space ' + ticket.slot + ', view ticket');
    button.style.left = position.x + '%';
    button.style.top = position.y + '%';
    button.style.setProperty('--park-angle', position.angle + 'deg');
    button.innerHTML = '<span class="vehicle-body" aria-hidden="true"><i></i></span><span class="camera-plate">' + escapeText(ticket.plate) + '</span>';
    $('camera-vehicles').append(button);
    return button;
}

function renderCamera() {
    const currentIds = new Set(slots.filter(slot => slot.ticket).map(slot => slot.ticket.id));
    for (const [id, vehicle] of cameraVehicles) {
        if (!currentIds.has(id) && !vehicle.departing) {
            queueDeparture(id);
        }
    }
    slots.forEach((slot, index) => {
        if (!slot.ticket || cameraVehicles.has(slot.ticket.id)) return;
        const position = cameraPosition(index);
        const element = cameraVehicle(slot.ticket, position);
        cameraVehicles.set(slot.ticket.id, {element, ticket:slot.ticket, position});
        if (cameraInitialized) queueArrival(slot.ticket.id);
    });
    const visibleSlots = viewSlots();
    const revision = visibleSlots.map(slot => slot.ticket ? slot.ticket.id + (slot.ticket.departing ? 'exit' : '') : '-').join(',');
    if (revision !== $('camera-slots').dataset.revision) {
        $('camera-slots').innerHTML = visibleSlots.map((slot, index) => {
            const position = cameraPosition(index);
            return '<div class="camera-space ' + (slot.ticket ? 'is-occupied' : '') +
                '" style="left:' + position.x + '%;top:' + position.y + '%"><span>' + slot.label +
                '</span><small>' + (slot.ticket ? (slot.ticket.departing ? 'LEAVING' : 'OCCUPIED') : 'FREE') + '</small></div>';
        }).join('');
        $('camera-slots').dataset.revision = revision;
    }
    cameraInitialized = true;
    $('camera-availability').textContent = visibleSlots.filter(slot => !slot.ticket).length + ' / ' + slots.length + ' spaces free';
    const previous = $('exit-vehicle').value;
    $('exit-vehicle').innerHTML = '<option value="">Choose a parked vehicle</option>' + slots.filter(slot => slot.ticket)
        .map(slot => '<option value="' + slot.ticket.id + '">' + slot.ticket.type + ' ' + escapeText(slot.ticket.plate) + ' / ' + slot.label + '</option>').join('');
    if ([...$('exit-vehicle').options].some(option => option.value === previous)) $('exit-vehicle').value = previous;
    updateSimulationControls();
}

function updateSimulationControls() {
    const full = slots.length > 0 && slots.every(slot => slot.ticket);
    const leaving = hasDepartures();
    $('simulate-car').disabled = !cameraOnline || simulationBusy || full || leaving;
    $('simulate-bike').disabled = !cameraOnline || simulationBusy || full || leaving;
    $('replay-arrivals').disabled = !cameraOnline || replaying || leaving || cameraVehicles.size === 0;
    $('simulate-exit').disabled = !cameraOnline || leaving || !$('exit-vehicle').value;
    $('entry-button').disabled = !cameraOnline || leaving;
}

function queueArrival(id) {
    const vehicle = cameraVehicles.get(id);
    if (!vehicle) return;
    vehicle.element.classList.add('awaiting-entry');
    const revision = cameraRevision;
    animationQueue = animationQueue.then(async () => {
        if (revision !== cameraRevision || !cameraVehicles.has(id) || vehicle.departing) return;
        await animateArrival(vehicle);
    }).catch(() => {
        vehicle.element.classList.remove('awaiting-entry');
        $('gate-arm').classList.remove('is-open');
        $('camera-status').textContent = 'Ready for arrivals';
    });
}

function queueDeparture(id) {
    const vehicle = cameraVehicles.get(id);
    const paid = payments.find(payment => payment.id === id);
    if (paid) vehicle.ticket = {...vehicle.ticket, exit:paid.exit, fee:paid.amount};
    vehicle.departing = true;
    vehicle.element.disabled = true;
    vehicle.element.classList.add('is-departing');
    vehicle.departure = animationQueue.then(() => animateDeparture(vehicle)).finally(() => {
        vehicle.element.remove();
        cameraVehicles.delete(id);
        $('gate-arm').classList.remove('is-open');
        $('exit-gate-arm').classList.remove('is-open');
        if (signedIn) render();
    });
    animationQueue = vehicle.departure.catch(() => {});
}

async function animateDeparture(vehicle) {
    const {element, ticket, position} = vehicle;
    if (!element.isConnected) return;
    element.classList.remove('awaiting-entry');
    $('camera-status').textContent = ticket.type + ' ' + ticket.plate + ' leaving ' + ticket.slot + ' → EXIT';
    $('exit-gate-arm').classList.add('is-open');
    if (!reducedMotion.matches) {
        const reverseAngle = position.angle === 0 ? 0 : 180;
        const animation = element.animate([
            {left:position.x + '%', top:position.y + '%', transform:'translate(-50%, -50%) rotate(' + reverseAngle + 'deg)', offset:0},
            {left:position.x + '%', top:'50%', transform:'translate(-50%, -50%) rotate(' + reverseAngle + 'deg)', offset:.3},
            {left:position.x + '%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:.45},
            {left:'95%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:.9},
            {left:'108%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:1}
        ], {duration:4200, easing:'ease-in-out', fill:'forwards'});
        await animation.finished;
    }
    $('exit-gate-arm').classList.remove('is-open');
    $('camera-status').textContent = ticket.type + ' exited. ' + ticket.slot + ' is now free.';
}

async function animateArrival(vehicle) {
    const {element, ticket, position} = vehicle;
    if (!element.isConnected) return;
    element.classList.remove('awaiting-entry');
    $('camera-status').textContent = ticket.type + ' ' + ticket.plate + ' arriving → ' + ticket.slot;
    $('gate-arm').classList.add('is-open');
    if (!reducedMotion.matches) {
        const animation = element.animate([
            {left:'-5%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:0},
            {left:'7%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:.18},
            {left:position.x + '%', top:'50%', transform:'translate(-50%, -50%) rotate(90deg)', offset:.58},
            {left:position.x + '%', top:'50%', transform:'translate(-50%, -50%) rotate(' + position.angle + 'deg)', offset:.73},
            {left:position.x + '%', top:position.y + '%', transform:'translate(-50%, -50%) rotate(' + position.angle + 'deg)', offset:1}
        ], {duration:4200, easing:'ease-in-out'});
        await animation.finished;
    }
    $('gate-arm').classList.remove('is-open');
    if (element.isConnected) $('camera-status').textContent = ticket.type + ' ' + ticket.plate + ' parked in ' + ticket.slot;
}

async function simulateArrival(type) {
    simulationBusy = true;
    updateSimulationControls();
    try {
        const plate = 'SIM-' + type[0] + '-' + Date.now().toString(36).toUpperCase();
        const ticket = await api('entry', {type, plate});
        await refreshAfterChange();
        toast(ticket.type + ' arrival started. Ticket ' + ticket.id + ' issued.');
    } catch (error) {
        toast(error.message);
    } finally {
        simulationBusy = false;
        updateSimulationControls();
    }
}

$('simulate-car').addEventListener('click', () => simulateArrival('Car'));
$('simulate-bike').addEventListener('click', () => simulateArrival('Bike'));
$('exit-vehicle').addEventListener('change', updateSimulationControls);
$('simulate-exit').addEventListener('click', () => {
    const ticket = slots.find(slot => slot.ticket?.id === $('exit-vehicle').value)?.ticket;
    if (ticket) openRelease(ticket);
});
$('payment-confirmed').addEventListener('change', () => {
    $('checkout-button').disabled = releaseBusy || !releaseTicket || !$('payment-confirmed').checked;
});
$('release-dialog').addEventListener('close', () => {
    if (!releaseBusy) releaseTicket = null;
});
$('release-dialog').addEventListener('cancel', event => {
    if (releaseBusy) event.preventDefault();
});
$('replay-arrivals').addEventListener('click', async () => {
    replaying = true;
    cameraRevision++;
    for (const vehicle of cameraVehicles.values()) vehicle.element.classList.add('awaiting-entry');
    for (const id of cameraVehicles.keys()) queueArrival(id);
    updateSimulationControls();
    await animationQueue;
    replaying = false;
    updateSimulationControls();
});
$('camera-view').addEventListener('change', event => {
    const entrance = event.target.value === 'gate';
    $('camera-viewport').classList.toggle('entrance-view', entrance);
    $('camera-name').textContent = entrance ? 'CAM 02' : 'CAM 01';
});
function updateCameraClock() {
    $('camera-clock').textContent = new Date().toLocaleString('en-GB', {hour12:false});
}

function showLogin() {
    signedIn = false;
    token = '';
    selected = null;
    releaseTicket = null;
    receipt = false;
    cameraOnline = false;
    cameraRevision++;
    for (const vehicle of cameraVehicles.values()) {
        for (const animation of vehicle.element.getAnimations()) animation.cancel();
        vehicle.element.remove();
    }
    cameraVehicles.clear();
    animationQueue = Promise.resolve();
    cameraInitialized = false;
    slots = [];
    payments = [];
    document.querySelectorAll('dialog[open]').forEach(dialog => dialog.close());
    $('workspace').hidden = true;
    $('login-page').hidden = false;
    window.scrollTo(0, 0);
    $('login-form').reset();
    $('attendant-password').type = 'password';
    $('vehicle-list').replaceChildren();
    $('payments-list').replaceChildren();
    $('camera-slots').replaceChildren();
    $('camera-slots').dataset.revision = '';
    $('ticket-details').replaceChildren();
    $('ticket-plate').textContent = '';
    $('ticket-subtitle').textContent = '';
    $('entry-form').reset();
    $('search').value = '';
    $('gate-arm').classList.remove('is-open');
    $('exit-gate-arm').classList.remove('is-open');
}

$('login-form').addEventListener('submit', async event => {
    event.preventDefault();
    $('login-button').disabled = true;
    $('login-error').textContent = '';
    try {
        await api('login', Object.fromEntries(new FormData(event.target)));
        $('attendant-password').value = '';
        await refreshAfterChange();
        if (!signedIn) throw new Error('Could not load the parking desk. Please try again.');
        toast('Welcome to your parking desk.');
    } catch (error) {
        $('login-error').textContent = error.message;
    } finally {
        $('login-button').disabled = false;
    }
});
$('show-password').addEventListener('change', event => {
    $('attendant-password').type = event.target.checked ? 'text' : 'password';
});
$('logout-button').addEventListener('click', async () => {
    $('logout-button').disabled = true;
    try {
        await api('logout', {});
        showLogin();
        toast('You have signed out.');
    } catch (error) {
        toast(error.message);
    } finally {
        $('logout-button').disabled = false;
    }
});
const workspaceViews = {
    overview: {label:'Overview', title:"Let's keep things moving.", caption:'A clear view of every space and every arrival.'},
    vehicles: {label:'Active vehicles', title:'Vehicles in the lot.', caption:'Track parking time, view tickets and manage checkouts.'},
    cctv: {label:'CCTV simulation', title:'Watch every movement.', caption:'Simulate vehicle arrivals and departures in your parking lot.'},
    earnings: {label:'Earnings', title:'Your parking collections.', caption:'Review daily payments, current parking fees and collection history.'},
    rates: {label:'Parking rates', title:'Clear rates for every stay.', caption:'Hourly charges for cars and bikes.'}
};

function showView() {
    const requested = window.location.hash.slice(1);
    const name = Object.prototype.hasOwnProperty.call(workspaceViews, requested) ? requested : 'overview';
    const view = workspaceViews[name];
    document.querySelectorAll('[data-view]').forEach(section => {
        section.hidden = section.dataset.view !== name;
    });
    document.querySelectorAll('nav .nav-link').forEach(link => {
        const active = link.getAttribute('href') === '#' + name;
        link.classList.toggle('active', active);
        if (active) link.setAttribute('aria-current', 'page');
        else link.removeAttribute('aria-current');
    });
    $('breadcrumb-page').textContent = view.label;
    $('page-title').textContent = view.title;
    $('page-caption').textContent = view.caption;
    $('page-eyebrow').hidden = name !== 'overview';
    document.title = 'Parkside · ' + view.label;
    window.scrollTo(0, 0);
}

function navigateTo(name) {
    if (window.location.hash !== '#' + name) window.location.hash = name;
    showView();
}

document.querySelectorAll('nav .nav-link').forEach(link => {
    link.addEventListener('click', event => {
        event.preventDefault();
        navigateTo(link.getAttribute('href').slice(1));
    });
});
window.addEventListener('hashchange', showView);
showView();
updateCameraClock();
setInterval(updateCameraClock, 1000);
setInterval(updateLiveValues, 1000);
$('report-date').addEventListener('change', () => {
    if (!$('report-date').value) $('report-date').value = reportToday;
    renderEarnings();
});
$('daily-bars').addEventListener('click', event => {
    const button = event.target.closest('[data-report-day]');
    if (!button) return;
    $('report-date').value = button.dataset.reportDay;
    renderEarnings();
});
refresh();
setInterval(() => { if (signedIn) refresh(); }, 5000);
