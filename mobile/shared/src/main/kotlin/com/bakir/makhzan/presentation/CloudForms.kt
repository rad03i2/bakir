package com.bakir.makhzan.presentation

import com.bakir.makhzan.core.cloud.NewUser
import com.bakir.makhzan.core.cloud.Perm
import com.bakir.makhzan.core.cloud.PermissionCatalog
import com.bakir.makhzan.core.cloud.PermissionPreset
import com.bakir.makhzan.core.cloud.CloudUser
import com.bakir.makhzan.core.cloud.UserPatch
import com.bakir.makhzan.core.logic.Numbers
import com.bakir.makhzan.core.logic.Phone
import com.bakir.makhzan.core.logic.TruckTotals
import com.bakir.makhzan.core.model.Customer
import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Payment
import com.bakir.makhzan.core.model.PaymentKind
import com.bakir.makhzan.core.model.PaymentMethod
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal
import java.time.LocalDate

private fun opt(v: BigDecimal): String = if (v.signum() == 0) "" else Numbers.plain(v)

// ------------------------------------------------------------------ الزبون

data class CustomerForm(
    val name: String = "",
    val phone: String = "",
    val phone2: String = "",
    val area: String = "",
    val category: String = "",
    val address: String = "",
    val notes: String = "",
    val openingBalance: String = "",
    val openingDate: LocalDate = LocalDate.now(),
    val creditLimit: String = "",
    val termDays: String = "",
    val remindersEnabled: Boolean = true,
) {
    companion object {
        fun empty(today: LocalDate) = CustomerForm(openingDate = today)
        fun from(c: Customer, today: LocalDate) = CustomerForm(
            c.name, c.phone, c.phone2, c.area, c.category, c.address, c.notes, opt(c.openingBalance), c.openingDate ?: today,
            opt(c.creditLimit), if (c.paymentTermDays == 0) "" else c.paymentTermDays.toString(), c.remindersEnabled,
        )
    }
}

data class CustomerFormResult(val customer: Customer? = null, val nameError: String? = null, val phoneError: String? = null, val openingError: String? = null) {
    val ok: Boolean get() = customer != null
}

object CustomerFormLogic {
    fun validate(form: CustomerForm, db: Database, editing: Customer?, now: Long, newId: () -> String): CustomerFormResult {
        val name = form.name.trim()
        if (name.isEmpty()) return CustomerFormResult(nameError = "اكتب اسم الزبون")
        if (db.customers.any { !it.deleted && it.id != editing?.id && it.name.trim() == name }) return CustomerFormResult(nameError = "يوجد زبون بنفس الاسم")
        if (form.phone.isNotBlank() && Phone.normalize(form.phone).isEmpty()) return CustomerFormResult(phoneError = "رقم الهاتف غير صالح (مثال: 0770 123 4567)")
        val opening = Numbers.parse(form.openingBalance)
        if (opening.signum() < 0) return CustomerFormResult(openingError = "الدين السابق لا يكون سالباً")
        val term = Numbers.parse(form.termDays).toInt().coerceIn(0, 3650)
        val base = editing ?: Customer(id = newId())
        return CustomerFormResult(
            base.copy(
                name = name, phone = form.phone.trim(), phone2 = form.phone2.trim(), area = form.area.trim(), category = form.category.trim(),
                address = form.address.trim(), notes = form.notes.trim(), openingBalance = opening,
                openingDate = if (opening.signum() > 0) form.openingDate else null,
                creditLimit = Numbers.parse(form.creditLimit).max(BigDecimal.ZERO), paymentTermDays = term,
                remindersEnabled = form.remindersEnabled, updatedAt = now,
            ),
        )
    }

    fun save(db: Database, c: Customer): Database =
        if (db.customers.any { it.id == c.id }) db.copy(customers = db.customers.map { if (it.id == c.id) c else it }) else db.copy(customers = db.customers + c)

    /** يُحذف الزبون الذي لا حركات ولا دين سابق عليه فقط (وإلا يضيع كشف حسابه). */
    fun checkDelete(db: Database, c: Customer): DeleteCheck =
        if (c.openingBalance.signum() > 0 || db.transactions.any { !it.deleted && it.customerId == c.id } || db.payments.any { !it.deleted && it.customerId == c.id }) {
            DeleteCheck("لا يمكن حذف زبون له دين سابق أو حركات. احذف حركاته أولاً أو اتركه.")
        } else DeleteCheck()

    fun delete(db: Database, id: String, now: Long): Database =
        db.copy(customers = db.customers.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })
}

// ------------------------------------------------------------------ التسديد والخصم والزيادة

data class PaymentForm(
    val kind: PaymentKind = PaymentKind.Payment,
    val amount: String = "",
    val date: LocalDate = LocalDate.now(),
    val method: PaymentMethod = PaymentMethod.Cash,
    val note: String = "",
) {
    companion object {
        /** نموذج جديد: الأشيع تسديد كامل الدين الحالي. */
        fun new(state: AppState, customerId: String, kind: PaymentKind, today: LocalDate): PaymentForm {
            val bal = state.accountOf(customerId).balance
            return PaymentForm(kind = kind, amount = if (kind == PaymentKind.Payment && bal.signum() > 0) Numbers.plain(bal) else "", date = today)
        }

        fun from(p: Payment) = PaymentForm(p.kind, Numbers.plain(p.amount), p.date, p.method, p.note)
    }
}

data class PaymentFormResult(val payment: Payment? = null, val amountError: String? = null) {
    val ok: Boolean get() = payment != null
}

object PaymentFormLogic {
    fun amountLabel(kind: PaymentKind) = when (kind) { PaymentKind.Discount -> "مبلغ الخصم"; PaymentKind.Charge -> "مبلغ الزيادة"; else -> "المبلغ المقبوض" }

    fun title(kind: PaymentKind, editing: Boolean) =
        (if (editing) "تعديل " else "") + when (kind) { PaymentKind.Discount -> "خصم للزبون"; PaymentKind.Charge -> "زيادة على الدين"; else -> "تسديد من الزبون" }

    /** «الرصيد بعد العملية: …» (يستبعد أثر القيد الحالي عند التعديل). */
    fun balanceAfter(state: AppState, customerId: String, form: PaymentForm, editing: Payment?): BigDecimal {
        var cur = state.accountOf(customerId).balance
        if (editing != null) cur -= if (editing.kind == PaymentKind.Charge) editing.amount else editing.amount.negate()
        val amount = Numbers.parse(form.amount)
        return if (form.kind == PaymentKind.Charge) cur + amount else cur - amount
    }

    fun validate(form: PaymentForm, customerId: String, editing: Payment?, now: Long, newId: () -> String, newReceiptNo: () -> String): PaymentFormResult {
        val amount = Numbers.parse(form.amount)
        if (amount.signum() <= 0) return PaymentFormResult(amountError = "اكتب مبلغاً أكبر من صفر")
        val base = editing ?: Payment(id = newId(), receiptNo = newReceiptNo())
        var p = base.copy(
            customerId = customerId, amount = amount, kind = form.kind,
            method = if (form.kind == PaymentKind.Payment) form.method else PaymentMethod.Cash,
            date = form.date, note = form.note.trim(), updatedAt = now,
        )
        if (p.receiptNo.isEmpty()) p = p.copy(receiptNo = newReceiptNo())
        return PaymentFormResult(p)
    }

    fun save(db: Database, p: Payment): Database =
        if (db.payments.any { it.id == p.id }) db.copy(payments = db.payments.map { if (it.id == p.id) p else it }) else db.copy(payments = db.payments + p)

    fun delete(db: Database, id: String, now: Long): Database =
        db.copy(payments = db.payments.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })
}

// ------------------------------------------------------------------ التريلة

data class TruckForm(
    val truckNo: String = "",
    val plate: String = "",
    val driverName: String = "",
    val driverPhone: String = "",
    val supplier: String = "",
    /** تاريخ الدخول (وصول التريلة). */
    val date: LocalDate = LocalDate.now(),
    val time: String = "",
    /** تاريخ شراء التريلة (يتبع تاريخ الدخول ما لم يُغيَّر). */
    val purchaseDate: LocalDate = date,
    /** تاريخ انتهاء التريلة يدوياً (اختياري). null = يُحسب من نفاد الكمية. */
    val closedDate: LocalDate? = null,
    val freight: String = "",
    val other: String = "",
    val note: String = "",
) {
    /** يغيّر تاريخ الدخول، ويتبعه تاريخ الشراء إن كان مساوياً له (لم يُغيَّر بنفسه). */
    fun withEntry(d: LocalDate): TruckForm = copy(date = d, purchaseDate = if (purchaseDate == date) d else purchaseDate)

    companion object {
        fun empty(today: LocalDate) = TruckForm(date = today, purchaseDate = today)
        fun from(t: Truck) = TruckForm(
            t.truckNo, t.plate, t.driverName, t.driverPhone, t.supplier, t.arrivedOn, t.arrivedTime ?: "", t.purchaseDate, t.extra.closedOn,
            opt(t.freightCost), opt(t.otherCosts), t.note,
        )
    }
}

data class TruckFormResult(val truck: Truck? = null, val timeError: String? = null, val closedError: String? = null) {
    val ok: Boolean get() = truck != null
}

object TruckFormLogic {
    private val TIME = Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$")

    /** الإيجار والمصروفات تُدخَل وتُعرض لمن يملك finance.view فقط. */
    fun validate(form: TruckForm, editing: Truck?, showFinance: Boolean, now: Long, newId: () -> String): TruckFormResult {
        var time = form.time.trim()
        if (time.isNotEmpty() && !TIME.matches(time)) return TruckFormResult(timeError = "اكتب الوقت هكذا 08:30")
        if (time.length == 4) time = "0$time"
        if (form.closedDate != null && form.closedDate.isBefore(form.date)) return TruckFormResult(closedError = "تاريخ الانتهاء قبل تاريخ الدخول")
        val keep = !showFinance && editing != null
        val base = editing ?: Truck(id = newId())
        return TruckFormResult(
            base.copy(
                truckNo = form.truckNo.trim(), plate = form.plate.trim(), driverName = form.driverName.trim(), driverPhone = form.driverPhone.trim(),
                supplier = form.supplier.trim(), arrivedOn = form.date, arrivedTime = time.ifEmpty { null },
                extra = base.extra.copy(purchasedOn = form.purchaseDate.takeIf { it != form.date }, closedOn = form.closedDate),
                freightCost = if (keep) editing!!.freightCost else Numbers.parse(form.freight).max(BigDecimal.ZERO),
                otherCosts = editing?.otherCosts ?: if (showFinance) Numbers.parse(form.other).max(BigDecimal.ZERO) else BigDecimal.ZERO,
                note = form.note.trim(), updatedAt = now,
            ),
        )
    }

    /** يحفظ التريلة؛ وإن تغيّر تاريخ شرائها تتبعه تواريخ منتجاتها (حركات الشراء). */
    fun save(db: Database, t: Truck): Database {
        val old = db.trucks.firstOrNull { it.id == t.id }
        val moveItems = old != null && old.purchaseDate != t.purchaseDate
        return db.copy(
            trucks = if (old != null) db.trucks.map { if (it.id == t.id) t.copy(
                extra = t.extra.copy(expenses = it.extra.expenses), otherCosts = it.otherCosts,
                updatedAt = maxOf(t.updatedAt, it.updatedAt + 1),
            ) else it } else db.trucks + t,
            transactions = if (!moveItems) db.transactions
            else db.transactions.map { if (it.truckId == t.id && !it.deleted) it.copy(date = t.purchaseDate, updatedAt = t.updatedAt) else it },
        )
    }

    /** إنهاء التريلة يدوياً (تاريخ انتهاء = اليوم أو يوم دخولها إن كان لاحقاً) أو إعادة فتحها ([close] = false). */
    fun setClosed(db: Database, id: String, close: Boolean, today: LocalDate, now: Long): Database =
        db.copy(
            trucks = db.trucks.map {
                if (it.id != id) it
                else it.copy(extra = it.extra.copy(closedOn = if (close) maxOf(today, it.arrivedOn) else null), updatedAt = now)
            },
        )

    /** تُحذف التريلة بعد حذف منتجاتها (حتى لا تتأثر كميات المخزون بلا قصد). */
    fun checkDelete(db: Database, t: Truck): DeleteCheck =
        if (TruckTotals.items(db, t.id).isNotEmpty()) DeleteCheck("لا يمكن حذف تريلة لها منتجات. احذف منتجاتها أولاً.") else DeleteCheck()

    fun delete(db: Database, id: String, now: Long): Database =
        db.copy(trucks = db.trucks.map { if (it.id == id) it.copy(deleted = true, updatedAt = now) else it })
}

// ------------------------------------------------------------------ المستخدمون (للمدير)

/** سطر مستخدم بقيم جاهزة للعرض. */
class UserItem(val model: CloudUser, selfId: String) {
    val isSelf: Boolean = model.id == selfId
    val name: String get() = model.fullName.ifEmpty { Display.login(model.email) }
    val login: String get() = Display.login(model.email)
    val initial: String get() = Display.initial(name)
    val isManager: Boolean get() = model.isManager
    val roleText: String get() = if (model.isManager) "مدير" else "مشرف"
    val presetText: String
        get() = if (model.isManager) "كل الصلاحيات" else when (model.preset) {
            "all" -> "كل الصلاحيات"
            "accountant" -> "محاسب"
            "cashier" -> "كاشير"
            "warehouse" -> "أمين مخزن"
            "viewer" -> "عرض فقط"
            else -> "${Display.num(BigDecimal(model.permissions.size))} صلاحية"
        }
    val active: Boolean get() = model.active
    val statusText: String get() = if (model.active) "فعّال" else "معطَّل"
    val statusKind: String get() = if (model.active) "ok" else "out"
    val toggleText: String get() = if (model.active) "تعطيل" else "تفعيل"
    val canToggle: Boolean get() = !isSelf
    val lastSeen: String
        get() = model.lastSignInAt?.let { s ->
            runCatching { java.time.OffsetDateTime.parse(s).atZoneSameInstant(java.time.ZoneId.systemDefault()) }.getOrNull()
                ?.let { "آخر دخول: " + Display.ltr(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.US).format(it)) }
        } ?: "لم يدخل بعد"
    val devicesText: String get() = if (model.devices > 0) "${Display.num(BigDecimal(model.devices))} جهاز" else ""

    companion object {
        fun sorted(users: List<CloudUser>, selfId: String): List<UserItem> =
            users.sortedWith(compareByDescending<CloudUser> { it.isManager }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.fullName }).map { UserItem(it, selfId) }
    }
}

data class UserForm(
    val login: String = "",
    val password: String = "",
    val fullName: String = "",
    val phone: String = "",
    val isManager: Boolean = false,
    val active: Boolean = true,
    val permissions: Set<String> = emptySet(),
    val preset: String? = null,
) {
    companion object {
        fun from(u: CloudUser) = UserForm(Display.login(u.email), "", u.fullName, u.phone, u.isManager, u.active, u.permissions.toSet(), u.preset.ifEmpty { null })
    }
}

data class UserFormErrors(val name: String? = null, val login: String? = null, val password: String? = null) {
    val any: Boolean get() = name != null || login != null || password != null
}

sealed interface UserFormResult {
    data class Invalid(val errors: UserFormErrors) : UserFormResult
    data class Create(val user: NewUser) : UserFormResult
    data class Update(val userId: String, val patch: UserPatch) : UserFormResult
}

object UserFormLogic {
    private val LOGIN = Regex("^[a-z0-9][a-z0-9._-]{2,29}$")

    /** صلاحيات القالب الجاهز (بلا إدارة المستخدمين: تخص المدير وحده). */
    fun applyPreset(form: UserForm, preset: PermissionPreset): UserForm =
        form.copy(permissions = preset.permissions.filter { it != Perm.USERS_MANAGE }.toSet(), preset = preset.key)

    fun togglePermission(form: UserForm, key: String, on: Boolean): UserForm =
        form.copy(permissions = if (on) form.permissions + key else form.permissions - key, preset = null)

    fun selectAll(form: UserForm, catalog: PermissionCatalog): UserForm =
        form.copy(permissions = catalog.groups.flatMap { g -> g.permissions.map { it.key } }.filter { it != Perm.USERS_MANAGE }.toSet(), preset = null)

    fun validate(form: UserForm, editing: CloudUser?, catalog: PermissionCatalog?): UserFormResult {
        if (form.fullName.isBlank()) return UserFormResult.Invalid(UserFormErrors(name = "اكتب اسم المستخدم الظاهر"))
        if (editing == null) {
            val l = form.login.trim()
            val plain = '@' in l
            if (l.length < 3 || (!plain && !LOGIN.matches(l.lowercase()))) {
                return UserFormResult.Invalid(UserFormErrors(login = "اسم الدخول: 3–30 حرفاً لاتينياً أو رقماً (يسمح بـ . _ -) أو بريد إلكتروني"))
            }
            if (form.password.length !in 8..72) return UserFormResult.Invalid(UserFormErrors(password = "كلمة المرور من 8 إلى 72 حرفاً"))
        }
        val role = if (form.isManager) "manager" else "supervisor"
        val perms = if (form.isManager) emptyList() else form.permissions.sorted()
        val preset = catalog?.presets?.firstOrNull { it.key == form.preset && it.permissions.filter { p -> p != Perm.USERS_MANAGE }.sorted() == perms }?.key ?: "custom"
        return if (editing == null) {
            UserFormResult.Create(NewUser(form.login.trim(), form.password, form.fullName.trim(), role, perms, form.phone.trim(), preset))
        } else {
            UserFormResult.Update(editing.id, UserPatch(form.fullName.trim(), form.phone.trim(), role, perms, preset, form.active))
        }
    }

    fun passwordError(password: String): String? = if (password.length !in 8..72) "كلمة المرور من 8 إلى 72 حرفاً" else null
}
