package com.zeny.desktop.seed.load

/**
 * Lê as seções de governança do arquivo (setores, turnos, modelos de checklist, tipos de limpeza e faxinas), com as
 * regras do contrato conferidas localmente. Os erros vão para os [Fields]; o item lido só vale sem erro no arquivo.
 */
internal object HousekeepingSections {
    private const val NAME_MAX = 80
    private const val SHIFT_NAME_MAX = 60
    private const val TEMPLATE_NAME_MAX = 120
    private const val LABEL_MAX = 200
    private const val UNIT_MAX = 20
    private const val OPTION_LABEL_MAX = 120
    private const val ITEM_KEY_RULE = "Use minúsculas, dígitos, _ e -, até 40."
    private val PRIORITY = 1..5
    private val LINEN_NIGHTS = 1..60
    private val CREDITS = 1..100
    private val FREQUENCY_DAYS = 1..365
    private val CREDIT_ROWS = 0..200
    private val SECTIONS = 1..30
    private val ITEMS = 1..100
    private val OPTIONS = 2..50
    private val RULES = 0..20
    private val RULE_REFS = 0..200
    private val ITEM_KEY = Regex("^[a-z0-9_-]{1,40}$")
    private val CONTEXTS =
        listOf("HOUSEKEEPING", "INSPECTION", "MAINTENANCE", "COMMON_AREA", "RESTAURANT", "EVENT", "OTHER")
    private val ITEM_TYPES = listOf("CHECK", "QUANTITY", "NUMBER", "TEXT", "SINGLE_CHOICE", "MULTI_CHOICE", "PHOTO")
    private val WITH_UNIT = setOf("QUANTITY", "NUMBER")
    private val WITH_OPTIONS = setOf("SINGLE_CHOICE", "MULTI_CHOICE")
    private val ITEM_FIELDS = setOf("key", "label", "type", "required", "unit", "options")

    fun department(f: Fields) = DepartmentLoad(f.text("name", NAME_MAX), f.path)

    fun shift(f: Fields) =
        ShiftLoad(
            department = f.text("department", LoadRules.REF_MAX),
            name = f.text("name", SHIFT_NAME_MAX),
            start = LoadRules.time(f, "start"),
            end = LoadRules.time(f, "end"),
            path = f.path,
        )

    fun checklistTemplate(f: Fields): ChecklistTemplateLoad {
        val itemKeys = UniqueKeys(f.errors, "a chave do item")
        return ChecklistTemplateLoad(
            name = f.text("name", TEMPLATE_NAME_MAX),
            context = f.choice("context", CONTEXTS),
            applicability =
                f
                    .objects(
                        "applicability",
                        RULES,
                        setOf("roomTypes", "cleaningTypes", "areas"),
                        required = true,
                    ).map(::rule),
            sections =
                f
                    .objects(
                        "sections",
                        SECTIONS,
                        setOf("title", "items"),
                        required = true,
                    ).map { section(it, itemKeys) },
            path = f.path,
        )
    }

    private fun rule(f: Fields): ApplicabilityLoad {
        val rule =
            ApplicabilityLoad(
                roomTypes = f.texts("roomTypes", RULE_REFS, LoadRules.REF_MAX),
                cleaningTypes = f.texts("cleaningTypes", RULE_REFS, LoadRules.REF_MAX),
                areas = f.texts("areas", RULE_REFS, LoadRules.REF_MAX),
            )
        val allPresent = f.has("roomTypes") && f.has("cleaningTypes") && f.has("areas")
        val allEmpty = listOf(rule.roomTypes, rule.cleaningTypes, rule.areas).all { it.isEmpty() }
        if (allPresent && allEmpty) {
            f.errors.add(
                f.path,
                "Ao menos uma das listas deve ter um item; para o modelo geral, use \"applicability\": [].",
            )
        }
        return rule
    }

    private fun section(
        f: Fields,
        itemKeys: UniqueKeys,
    ) = ChecklistSectionLoad(
        title = f.text("title", TEMPLATE_NAME_MAX),
        items = f.objects("items", ITEMS, ITEM_FIELDS, required = true).map { item(it, itemKeys) },
    )

    private fun item(
        f: Fields,
        itemKeys: UniqueKeys,
    ): ChecklistItemLoad {
        val key = f.matching("key", ITEM_KEY, ITEM_KEY_RULE).also { itemKeys.check(f.at("key"), it) }
        val type = f.choice("type", ITEM_TYPES)
        val unit = f.optionalText("unit", UNIT_MAX)
        if (type.isNotEmpty() && f.has("unit") && type !in WITH_UNIT) {
            f.errors.add(f.at("unit"), "Só nos itens QUANTITY e NUMBER.")
        }
        return ChecklistItemLoad(key, f.text("label", LABEL_MAX), type, f.flag("required"), unit, options(f, type))
    }

    private fun options(
        f: Fields,
        type: String,
    ): List<ChoiceOptionLoad> {
        if (type in WITH_OPTIONS) {
            val values = UniqueKeys(f.errors, "o valor da opção")
            return f.objects("options", OPTIONS, setOf("value", "label"), required = true).map { o ->
                val value = o.matching("value", ITEM_KEY, ITEM_KEY_RULE).also { values.check(o.at("value"), it) }
                ChoiceOptionLoad(value, o.text("label", OPTION_LABEL_MAX))
            }
        }
        if (type.isNotEmpty() &&
            f.has("options")
        ) {
            f.errors.add(f.at("options"), "Só nos itens SINGLE_CHOICE e MULTI_CHOICE.")
        }
        return emptyList()
    }

    fun cleaningType(f: Fields): CleaningTypeLoad {
        val roomTypes = UniqueKeys(f.errors, "o tipo de UH")
        val credits =
            f.objects("credits", CREDIT_ROWS, setOf("roomType", "credits"), required = true).map { c ->
                CreditLoad(c.text("roomType", LoadRules.REF_MAX), c.integer("credits", CREDITS), c.path)
                    .also { roomTypes.check(it.path, it.roomType) }
            }
        return CleaningTypeLoad(
            code = LoadRules.code(f, "code"),
            name = f.text("name", NAME_MAX),
            defaultPriority = f.integer("defaultPriority", PRIORITY),
            requiresInspection = f.flag("requiresInspection"),
            linenChangeEveryNights = f.optionalInteger("linenChangeEveryNights", LINEN_NIGHTS),
            checklistTemplate = f.optionalText("checklistTemplate", TEMPLATE_NAME_MAX),
            credits = credits,
            path = f.path,
        )
    }

    fun scheduledCleaning(f: Fields): ScheduledCleaningLoad {
        if (f.has("room") == f.has("area")) f.errors.add(f.path, "Informe room ou area, um só.")
        return ScheduledCleaningLoad(
            room = f.optionalText("room", LoadRules.REF_MAX),
            area = f.optionalText("area", LoadRules.REF_MAX),
            cleaningType = LoadRules.code(f, "cleaningType"),
            frequencyDays = f.integer("frequencyDays", FREQUENCY_DAYS),
            lastDoneOn = LoadRules.date(f, "lastDoneOn"),
            path = f.path,
        )
    }
}
