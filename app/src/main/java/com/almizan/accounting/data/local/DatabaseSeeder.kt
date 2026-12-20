package com.almizan.accounting.data.local

import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator

object DatabaseSeeder {

    fun defaultChartOfAccounts(): List<AccountEntity> = listOf(
        // 1000 Assets
        AccountEntity(code = SystemAccountCode.CASH_IQD, nameAr = "الصندوق الرئيسي (دينار)", nameEn = "Main Cash IQD", type = AccountType.ASSET, parentCode = "1100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.CASH_USD, nameAr = "صندوق الدولار (USD)", nameEn = "Cash USD", type = AccountType.ASSET, parentCode = "1100", currency = "USD", isSystem = true),
        AccountEntity(code = SystemAccountCode.BANK, nameAr = "الحساب المصرفي / البنك", nameEn = "Bank Account", type = AccountType.ASSET, parentCode = "1100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.ACCOUNTS_RECEIVABLE, nameAr = "ذمم العملاء (المدينون)", nameEn = "Accounts Receivable", type = AccountType.ASSET, parentCode = "1100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.INVENTORY, nameAr = "المخزون السلعي", nameEn = "Merchandise Inventory", type = AccountType.ASSET, parentCode = "1100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.FURNITURE, nameAr = "الأثاث والتجهيزات", nameEn = "Furniture & Fixtures", type = AccountType.ASSET, parentCode = "1200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.EQUIPMENT, nameAr = "الأجهزة والمعدات", nameEn = "Equipment", type = AccountType.ASSET, parentCode = "1200", currency = "IQD", isSystem = false),

        // 2000 Liabilities
        AccountEntity(code = SystemAccountCode.ACCOUNTS_PAYABLE, nameAr = "ذمم الموردين (الدائنون)", nameEn = "Accounts Payable", type = AccountType.LIABILITY, parentCode = "2100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.TAX_PAYABLE, nameAr = "ضرائب مستحقة الدفع", nameEn = "Tax Payable", type = AccountType.LIABILITY, parentCode = "2100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.ACCRUED_EXPENSES, nameAr = "مصاريف ورواتب مستحقة", nameEn = "Accrued Expenses", type = AccountType.LIABILITY, parentCode = "2100", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.LOANS_PAYABLE, nameAr = "قروض والتزامات طويلة الأجل", nameEn = "Long-Term Loans", type = AccountType.LIABILITY, parentCode = "2200", currency = "IQD", isSystem = false),

        // 3000 Equity
        AccountEntity(code = SystemAccountCode.OWNERS_CAPITAL, nameAr = "رأس المال", nameEn = "Owner Capital", type = AccountType.EQUITY, parentCode = "3100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.RETAINED_EARNINGS, nameAr = "الأرباح المحتجزة", nameEn = "Retained Earnings", type = AccountType.EQUITY, parentCode = "3100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.OWNERS_DRAWINGS, nameAr = "المسحوبات الشخصية", nameEn = "Owner Drawings", type = AccountType.EQUITY, parentCode = "3100", currency = "IQD", isSystem = false),

        // 4000 Revenue
        AccountEntity(code = SystemAccountCode.SALES_REVENUE, nameAr = "إيرادات المبيعات", nameEn = "Sales Revenue", type = AccountType.REVENUE, parentCode = "4100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.SERVICE_REVENUE, nameAr = "إيرادات الخدمات والعمولات", nameEn = "Service Revenue", type = AccountType.REVENUE, parentCode = "4100", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.PURCHASE_DISCOUNT, nameAr = "خصم مكتسب (مشتريات)", nameEn = "Purchase Discounts", type = AccountType.REVENUE, parentCode = "4100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.OTHER_REVENUE, nameAr = "إيرادات أخرى", nameEn = "Other Revenue", type = AccountType.REVENUE, parentCode = "4100", currency = "IQD", isSystem = false),

        // 5000 Expenses & Cost of Sales
        AccountEntity(code = SystemAccountCode.COGS, nameAr = "تكلفة البضاعة المباعة", nameEn = "Cost of Goods Sold", type = AccountType.EXPENSE, parentCode = "5100", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.SALARIES_EXPENSE, nameAr = "الرواتب والأجور", nameEn = "Salaries & Wages", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.RENT_EXPENSE, nameAr = "الإيجارات", nameEn = "Rent Expense", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.UTILITIES_EXPENSE, nameAr = "الكهرباء والماء والإنترنت", nameEn = "Utilities Expense", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.TRANSPORT_EXPENSE, nameAr = "النقل والتوصيل", nameEn = "Transport & Delivery", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.MAINTENANCE_EXPENSE, nameAr = "الصيانة والتشغيل", nameEn = "Maintenance", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.MARKETING_EXPENSE, nameAr = "التسويق والإعلان", nameEn = "Marketing Expense", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = false),
        AccountEntity(code = SystemAccountCode.SALES_DISCOUNT, nameAr = "خصم مسموح به (مبيعات)", nameEn = "Sales Discounts", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = true),
        AccountEntity(code = SystemAccountCode.GENERAL_EXPENSE, nameAr = "مصاريف نثرية وعامة", nameEn = "General Expenses", type = AccountType.EXPENSE, parentCode = "5200", currency = "IQD", isSystem = true)
    )

    fun defaultUsers(): List<UserEntity> = listOf(
        UserEntity(
            fullName = "المدير العام",
            username = "admin",
            pinHash = AccountingCalculator.hashPin("1234"),
            role = UserRole.ADMIN,
            isActive = true
        ),
        UserEntity(
            fullName = "المحاسب الرئيسي",
            username = "accountant",
            pinHash = AccountingCalculator.hashPin("2222"),
            role = UserRole.ACCOUNTANT,
            isActive = true
        ),
        UserEntity(
            fullName = "موظف المبيعات",
            username = "cashier",
            pinHash = AccountingCalculator.hashPin("3333"),
            role = UserRole.CASHIER,
            isActive = true
        )
    )
}
