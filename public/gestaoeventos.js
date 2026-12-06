const TOKEN_KEY = "turma_do_printy_token";
const $ = (id) => document.getElementById(id);
const esc = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#039;" }[char]));
const money = (cents) => new Intl.NumberFormat("pt-BR", { style: "currency", currency: "BRL" }).format((Number(cents) || 0) / 100);
const date = (value, withTime = false) => {
  if (!value) return "Data não informada";
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return "Data não informada";
  return new Intl.DateTimeFormat("pt-BR", withTime ? { dateStyle: "short", timeStyle: "short" } : { dateStyle: "long", timeZone: "UTC" }).format(parsed);
};
let registrations = [];

const answerFields = [
  ["igreja", "Igreja / organização"], ["contratante", "Contratante"], ["whatsapp", "Telefone / WhatsApp"],
  ["taxDocumentType", "Documento fiscal"], ["taxDocument", "CNPJ / CPF", "document"], ["presentationName", "Tipo de evento"],
  ["presentationKey", "Código do formato"], ["historia", "História escolhida"], ["dia", "Dia"], ["mes", "Mês"], ["ano", "Ano"],
  ["horario", "Horário"], ["localEvento", "Local do evento"], ["publicoEstimado", "Tamanho do público"],
  ["endereco", "Endereço"], ["cidade", "Cidade"], ["cep", "CEP"], ["pais", "País"], ["elementosEvento", "Elementos do evento"],
  ["proposalInstallments", "Parcelas"], ["proposalInstallmentCents", "Valor estimado da parcela", "money"],
  ["proposalFinancedTotalCents", "Total parcelado", "money"], ["basePriceCents", "Valor base", "money"],
  ["finalPriceCents", "Total antes dos juros", "money"], ["couponCode", "Cupom aplicado"], ["couponDiscountCents", "Desconto do cupom", "money"],
  ["transportAmountCents", "Transporte", "money"], ["transportTripType", "Percurso"], ["transportCityA", "Cidade de saída"],
  ["transportCityB", "Cidade de destino"], ["transportDescription", "Resumo da viagem"], ["mealAmountCents", "Alimentação", "money"],
  ["mealSelectionDescription", "Refeições previstas"], ["lodgingRequired", "Hospedagem necessária"]
];

function paymentTone(payment) {
  if (payment.status === "CONFIRMED" || Number(payment.remainingCents || 0) <= 0) return ["paid", "Pago"];
  if (payment.status === "REVIEW") return ["review", "Em análise"];
  const due = payment.dueDate ? Date.parse(`${payment.dueDate.slice(0, 10)}T00:00:00Z`) : 0;
  const today = new Date(); today.setUTCHours(0, 0, 0, 0);
  const lateDays = due ? Math.floor((today.getTime() - due) / 86400000) : 0;
  if (lateDays > 3) return ["late", "Atrasado"];
  if (lateDays > 0) return ["pending", "Pendente"];
  return ["on-time", "Em dia"];
}

function overallTone(record) {
  const payments = record.workflow?.payments || [];
  const first = payments.find((payment) => Number(payment.order) === 1) || payments[0];
  if (first && (Number(first.remainingCents || 0) <= 0 || first.status === "CONFIRMED")) return ["paid", "Confirmado"];
  if (!record.term?.isDraft && payments.some((payment) => payment.status !== "CONFIRMED" && payment.dueDate && (Date.now() - Date.parse(`${payment.dueDate}T00:00:00Z`)) / 86400000 >= 15)) return ["cancelled", "Cancelado"];
  return ["pending", "Em aberto"];
}

function valueForAnswer(value, format) {
  if (value == null || String(value).trim() === "") return "";
  if (format === "money") return money(value);
  if (format === "document") {
    const digits = String(value).replace(/\D/g, "");
    if (digits.length === 11) return digits.replace(/(\d{3})(\d{3})(\d{3})(\d{2})/, "$1.$2.$3-$4");
    if (digits.length === 14) return digits.replace(/(\d{2})(\d{3})(\d{3})(\d{4})(\d{2})/, "$1.$2.$3/$4-$5");
  }
  return String(value);
}

function field(label, value) {
  if (!value) return "";
  return `<div class="field"><small>${esc(label)}</small><strong>${esc(value)}</strong></div>`;
}

function renderPayment(payment) {
  const [tone, label] = paymentTone(payment);
  const order = Number(payment.order) || 0;
  const reported = payment.userReportedAt ? ` · registrado ${date(payment.userReportedAt, true)}` : "";
  return `<div class="payment"><span class="dot dot--${tone}" aria-hidden="true"></span><div class="payment-copy"><strong>${order}ª parcela · ${esc(payment.amount || money(payment.amountCents))} · ${label}</strong><br><span>Vencimento: ${esc(payment.dueDate ? date(payment.dueDate) : "A definir")} · pago: ${esc(payment.paid || money(payment.paidCents))}${reported}</span></div></div>`;
}

function updateLabel(update) {
  const payload = update.payload || {};
  if (update.kind === "PAYMENT_REPORTED") return `Pagamento registrado · ${Number(payload.order) || ""}ª parcela · ${money(payload.amountCents)}`;
  if (update.kind === "PAYMENT_CONFIRMED") return `Pagamento confirmado · ${Number(payload.order) || ""}ª parcela`;
  return String(update.kind || "Atualização").replaceAll("_", " ").toLowerCase().replace(/^\w/, (letter) => letter.toUpperCase());
}

function renderUpdates(record) {
  const updates = record.updates || [];
  const created = record.term?.createdAt ? [{ kind: "CADASTRO", payload: {}, createdAt: record.term.createdAt }] : [];
  const rows = [...updates, ...created].sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));
  return rows.length ? rows.map((update) => `<div class="update"><span class="dot ${update.kind === "PAYMENT_REPORTED" || update.kind === "PAYMENT_CONFIRMED" ? "dot--paid" : ""}" aria-hidden="true"></span><div class="update-copy"><strong>${esc(updateLabel(update))}</strong></div><time>${esc(date(update.createdAt, true))}</time></div>`).join("") : `<p class="empty">Nenhuma atualização registrada.</p>`;
}

function renderLogistics(record) {
  const workflow = record.workflow || {};
  const lodging = workflow.lodging;
  const lodgingInfo = lodging ? [lodging.hotelName, lodging.phone, lodging.address, lodging.checkIn && `Entrada: ${date(lodging.checkIn)}`, lodging.checkOut && `Saída: ${date(lodging.checkOut)}`, lodging.notes].filter(Boolean).join("\n") : "Sem dados enviados";
  const photos = Object.entries(workflow.venuePhotos || {}).map(([slot, photo]) => `${({ stage: "Palco", audience: "Público", entrance: "Entrada" })[slot]}: ${photo?.fileName || "não enviada"}`).join("\n");
  const team = (workflow.teamMembers || []).map((member, index) => `${member.name || `Integrante ${index + 1}`}${member.heightCm ? ` · ${member.heightCm} cm` : ""}${member.weightKg ? ` · ${member.weightKg} kg` : ""}`).join("\n") || "Sem integrantes cadastrados";
  const video = workflow.promoVideo?.fileName || "Ainda não enviado";
  const expenses = (workflow.expenseNotes || []).map((note) => `${note.title}: ${note.amount || money(note.amountCents)}`).join("\n") || "Nenhuma despesa registrada";
  return `<div class="fields">${field("Hospedagem", lodgingInfo)}${field("Fotos do local", photos || "Não enviadas")}${field("Equipe", team)}${field("Vídeo de divulgação", video)}${field("Despesas registradas", expenses)}</div>`;
}

function renderRegistration(record) {
  const answers = record.term?.answers || {};
  const [tone, status] = overallTone(record);
  const name = answers.igreja || answers.contratante || record.account?.name || "Cadastro de evento";
  const subtitle = [answers.contratante, record.account?.username ? `@${record.account.username}` : ""].filter(Boolean).join(" · ");
  const eventDate = answers.dia && answers.mes && answers.ano ? `${answers.dia} de ${answers.mes} de ${answers.ano}` : date(record.term?.eventDate);
  const details = answerFields.map(([key, label, format]) => field(label, valueForAnswer(answers[key], format))).join("");
  const payments = record.workflow?.payments || [];
  const total = payments.reduce((sum, payment) => sum + Number(payment.amountCents || 0), 0);
  const paid = payments.reduce((sum, payment) => sum + Number(payment.paidCents || 0), 0);
  const paymentSection = payments.length
    ? `<div class="payments">${payments.map(renderPayment).join("")}<div class="field"><small>Total recebido / total parcelado</small><strong>${esc(money(paid))} / ${esc(money(total))}</strong></div></div>`
    : `<p class="empty">Ainda não há pagamentos vinculados a este cadastro.</p>`;
  return `<details class="registration" data-search="${esc([name, subtitle, answers.cidade, answers.contratante, answers.igreja, record.account?.username].join(" ").toLocaleLowerCase("pt-BR"))}"><summary><span class="person"><strong>${esc(name)}</strong><span>${esc(subtitle || (record.account ? "Conta vinculada" : "Cadastro sem conta vinculada"))}</span></span><span class="register-date">${esc(eventDate)}</span><span class="tag tag--${tone}">${status}</span></summary><div class="content"><section class="section"><h2>Contratante e evento</h2><div class="fields">${details}${field("Conta criada", record.account?.name || "")}${field("Login", record.account?.username || "")}${field("Cadastro recebido", date(record.term?.createdAt, true))}</div></section><section class="section"><h2>Pagamentos</h2>${paymentSection}</section><section class="section"><h2>Materiais e logística</h2>${renderLogistics(record)}</section><section class="section"><h2>Atualizações</h2><div class="updates">${renderUpdates(record)}</div></section></div></details>`;
}

function render() {
  const search = $("searchInput").value.trim().toLocaleLowerCase("pt-BR");
  const visible = registrations.filter((record) => {
    const searchable = [record.term?.answers?.igreja, record.term?.answers?.contratante, record.term?.answers?.cidade, record.account?.username].join(" ").toLocaleLowerCase("pt-BR");
    return searchable.includes(search);
  });
  $("registrationCount").textContent = `${registrations.length} cadastro${registrations.length === 1 ? "" : "s"}`;
  $("registrationList").innerHTML = visible.length ? visible.map(renderRegistration).join("") : `<p class="empty">${registrations.length ? "Nenhum cadastro corresponde à busca." : "Ainda não há cadastros de eventos."}</p>`;
}

async function load(silent = false) {
  const token = localStorage.getItem(TOKEN_KEY) || "";
  if (!token) { location.href = "/auth.html?next=%2Fgestaoeventos"; return; }
  if (!silent) { $("loadingState").hidden = false; $("errorState").hidden = true; }
  try {
    const response = await fetch("/api/admin/gestaoeventos", { headers: { Authorization: `Bearer ${token}` }, cache: "no-store" });
    const data = await response.json().catch(() => ({}));
    if (response.status === 401 || response.status === 403) { location.href = "/auth.html?next=%2Fgestaoeventos"; return; }
    if (!response.ok) throw new Error(data.error || "Não foi possível carregar a gestão de eventos.");
    registrations = data.registrations || [];
    $("loadingState").hidden = true;
    render();
  } catch (error) {
    $("loadingState").hidden = true;
    $("errorState").hidden = false;
    $("errorState").textContent = error.message || "Não foi possível carregar a gestão de eventos.";
  }
}

$("searchInput").addEventListener("input", render);
$("refreshButton").addEventListener("click", () => { void load(); });
$("logoutButton").addEventListener("click", () => {
  localStorage.removeItem(TOKEN_KEY);
  location.href = "/auth.html?next=%2Fgestaoeventos";
});
window.setInterval(() => { if (!document.hidden) void load(true); }, 60000);
void load();
