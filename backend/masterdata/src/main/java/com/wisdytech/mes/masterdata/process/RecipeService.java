package com.wisdytech.mes.masterdata.process;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wisdytech.mes.masterdata.process.ProcessDtos.CopyVersion;
import com.wisdytech.mes.masterdata.process.ProcessDtos.CreateRecipe;
import com.wisdytech.mes.masterdata.process.ProcessDtos.FormationStepInput;
import com.wisdytech.mes.masterdata.process.ProcessDtos.FormationStepView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.MixingStepInput;
import com.wisdytech.mes.masterdata.process.ProcessDtos.MixingStepView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessFormOptions;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessMaterial;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessModel;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessOperation;
import com.wisdytech.mes.masterdata.process.ProcessDtos.ProcessParam;
import com.wisdytech.mes.masterdata.process.ProcessDtos.RecipeMaterialInput;
import com.wisdytech.mes.masterdata.process.ProcessDtos.RecipeMaterialView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.RecipeParamInput;
import com.wisdytech.mes.masterdata.process.ProcessDtos.RecipeParamView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.RecipeView;
import com.wisdytech.mes.masterdata.process.ProcessDtos.UpdateRecipe;
import com.wisdytech.mes.masterdata.process.ProcessRefs.MaterialRef;
import com.wisdytech.mes.masterdata.process.ProcessRefs.ModelRef;
import com.wisdytech.mes.masterdata.process.ProcessRefs.OperationRef;
import com.wisdytech.mes.masterdata.process.ProcessRefs.ParamRef;
import com.wisdytech.mes.masterdata.route.ProductOperations;
import com.wisdytech.mes.masterdata.route.ProductOperations.OperationGroup;
import com.wisdytech.mes.platform.AuditLog;
import com.wisdytech.mes.platform.BusinessException;
import com.wisdytech.mes.platform.data.Completeness;
import com.wisdytech.mes.platform.data.DataStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.wisdytech.mes.masterdata.process.ProcessRefs.blankToNull;
import static com.wisdytech.mes.masterdata.process.ProcessRefs.plain;

/**
 * 配方的业务规则（2026-11-21 决策）：
 * <ul>
 *   <li>一个配方 = 产品 + 工序 + 设备型号（可以为空 = 这道工序的所有型号通用）+ 版本；三种类型：
 *   参数配方、匀浆制胶配方、化成分容工步配方；同一产品 + 工序 + 型号的各版本类型要一样；</li>
 *   <li>参数（三种都可以有）：只能是这道工序的过程特性和设备设定；设备设定填设定值 + 允许范围（下发还是校验看设备调哪个接口），
 *   过程特性填允许范围；数值型设备设定可以只填范围、不填设定值（2026-11-22 用户定：作业指导书常只给"≥40""5～20"），
 *   启用前设定值和范围至少填一个；文本 / 是否设定必须填设定值；</li>
 *   <li>匀浆制胶：物料配比按干料 %（合计 100），溶剂不填配比，加入量按目标固含量算：
 *   物料加入量 = 干料配比 × 目标固含量 ÷ 物料固含量，溶剂 = 100 − 其他物料；工步的投料比例同一物料合计 100；</li>
 *   <li>化成分容：工步按类型填电流、电压、截止条件；工步在设备厂家系统里维护时，只填设备配方号也可以启用；</li>
 *   <li>启用后不能改，要改就复制出新版本；只有草稿能删除；可以复制给别的产品；
 *   同一产品 + 工序 + 型号里，已启用、生效日期不晚于今天的版本中最新的那个是生产时用的版本。</li>
 * </ul>
 */
@Service
class RecipeService {

    static final String ENTITY = "masterdata.recipe";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** 合计 100 时允许的误差 */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private final RecipeMapper mapper;
    private final ProcessRefs refs;
    private final ProductOperations productOperations;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    RecipeService(RecipeMapper mapper, ProcessRefs refs, ProductOperations productOperations, AuditLog audit,
                  JdbcClient jdbc) {
        this.mapper = mapper;
        this.refs = refs;
        this.productOperations = productOperations;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---------- 内部模型 ----------

    private record Param(long paramId, BigDecimal target, BigDecimal lowerLimit, BigDecimal upperLimit,
                         String targetText, String remark) {
    }

    private record Mat(long materialId, MaterialKind kind, BigDecimal dryRatio, BigDecimal solidContent,
                       String remark) {
    }

    private record Mix(MixingAction action, Long materialId, BigDecimal feedPercent, BigDecimal feedTolerance,
                       BigDecimal durationMin, BigDecimal durationTol, BigDecimal revolutionRpm,
                       BigDecimal revolutionTol, BigDecimal dispersionRpm, BigDecimal dispersionTol,
                       BigDecimal temperatureC, BigDecimal temperatureTol, BigDecimal vacuumKpa,
                       BigDecimal vacuumTol, String remark) {
    }

    private record Form(FormationStepType type, BigDecimal currentA, BigDecimal voltageV, BigDecimal durationMin,
                        BigDecimal cutoffVoltageV, BigDecimal cutoffCurrentA, BigDecimal cutoffCapacityAh,
                        BigDecimal temperatureC, boolean capacityStep, String remark) {
    }

    private record Content(List<Param> params, List<Mat> materials, List<Mix> mixing, List<Form> formation) {
        static final Content EMPTY = new Content(List.of(), List.of(), List.of(), List.of());

        int size() {
            return params.size() + materials.size() + mixing.size() + formation.size();
        }
    }

    // ---------- 查询 ----------

    @Transactional(readOnly = true)
    List<RecipeView> list() {
        List<Recipe> all = mapper.selectList(Wrappers.<Recipe>lambdaQuery().orderByDesc(Recipe::getUpdatedAt));
        Map<Long, Content> contents = loadContent(null);
        Refs r = refs();
        Set<Long> current = currentIds(all);
        return all.stream().map(x -> view(x, contents.getOrDefault(x.getId(), Content.EMPTY), r,
                current.contains(x.getId()), false)).toList();
    }

    @Transactional(readOnly = true)
    RecipeView get(long id) {
        return fullView(load(id));
    }

    @Transactional(readOnly = true)
    ProcessFormOptions formOptions() {
        List<ProcessMaterial> materials = refs.materials().values().stream()
                .map(m -> new ProcessMaterial(m.id(), m.code(), m.name(), m.spec(), m.type(), m.status())).toList();
        List<ProcessOperation> operations = refs.operations().values().stream()
                .map(o -> new ProcessOperation(o.id(), o.code(), o.names(), o.status())).toList();
        List<ProcessParam> params = refs.params().values().stream().filter(ParamRef::forRecipe)
                .map(ProcessStandardService::option).toList();
        List<ProcessModel> models = refs.models().values().stream()
                .map(m -> new ProcessModel(m.id(), m.code(), m.name(), m.supplierName(), m.operationIds(), m.status()))
                .toList();
        return new ProcessFormOptions(materials, operations, params, models);
    }

    @Transactional(readOnly = true)
    List<OperationGroup> operationGroups(long materialId) {
        return productOperations.groups(materialId);
    }

    // ---------- 保存 ----------

    @Transactional
    RecipeView create(CreateRecipe request) {
        Recipe x = new Recipe();
        x.setRecipeType(request.recipeType());
        x.setMaterialId(request.materialId());
        x.setOperationId(request.operationId());
        x.setStatus(DataStatus.initial(request.activate()));
        apply(x, request.equipmentModelId(), request.revision(), request.effectiveDate(),
                request.equipmentRecipeCode(), request.targetSolidContent(), request.remark(), request.ext());
        Content content = content(x.getRecipeType(), request.params(), request.materials(), request.mixingSteps(),
                request.formationSteps());
        Refs r = refs();
        checkContent(x, content, r);
        if (x.getStatus() != DataStatus.DRAFT) {
            completeness(x, content, r).requireIfNotDraft(x.getStatus());
            checkActivatable(x, content, r);
        }
        insert(x);
        saveContent(x.getId(), content);
        RecipeView created = fullView(mapper.selectById(x.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created));
        return created;
    }

    @Transactional
    RecipeView update(long id, UpdateRecipe request) {
        Recipe x = load(id);
        if (!x.getVersion().equals(request.version())) {
            throw BusinessException.staleVersion();
        }
        RecipeView before = fullView(x);
        ProcessRefs.requireDraft(x.getStatus(), label(before));
        apply(x, request.equipmentModelId(), request.revision(), request.effectiveDate(),
                request.equipmentRecipeCode(), request.targetSolidContent(), request.remark(), request.ext());
        Content content = content(x.getRecipeType(), request.params(), request.materials(), request.mixingSteps(),
                request.formationSteps());
        checkContent(x, content, refs());
        try {
            if (mapper.updateById(x) == 0) {
                throw BusinessException.staleVersion();
            }
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.process.revisionDuplicated", x.getRevision());
        }
        deleteContent(id);
        saveContent(id, content);
        RecipeView after = fullView(mapper.selectById(id));
        audit.record(ENTITY, id, AuditLog.UPDATE, label(after), Map.of("before", before, "after", after));
        return after;
    }

    /** 复制为新版本（升版），也可以复制给别的产品（工序、设备型号不变）。 */
    @Transactional
    RecipeView copy(long id, CopyVersion request) {
        Recipe source = load(id);
        Recipe x = new Recipe();
        x.setRecipeType(source.getRecipeType());
        x.setMaterialId(request.materialId() == null ? source.getMaterialId() : request.materialId());
        x.setOperationId(source.getOperationId());
        x.setStatus(DataStatus.DRAFT);
        apply(x, source.getEquipmentModelId(), request.revision(), LocalDate.now(), source.getEquipmentRecipeCode(),
                source.getTargetSolidContent(), source.getRemark(), source.getExt());
        Content content = loadContent(id).getOrDefault(id, Content.EMPTY);
        checkContent(x, content, refs());
        insert(x);
        saveContent(x.getId(), content);
        RecipeView created = fullView(mapper.selectById(x.getId()));
        audit.record(ENTITY, created.id(), AuditLog.CREATE, label(created), Map.of("after", created, "copiedFrom", id));
        return created;
    }

    @Transactional
    void delete(long id) {
        Recipe x = load(id);
        x.getStatus().checkDeletable();
        RecipeView before = fullView(x);
        deleteContent(id);
        mapper.deleteById(x);
        audit.record(ENTITY, id, AuditLog.DELETE, label(before), Map.of("before", before));
    }

    /** 批量启用：有一个没填完，整批都不启用。 */
    @Transactional
    void activate(List<Long> ids) {
        List<Recipe> targets = ids.stream().distinct().map(this::load).toList();
        Map<Long, Content> contents = loadContent(null);
        Refs r = refs();
        Completeness.Batch batch = Completeness.batch();
        for (Recipe x : targets) {
            batch.add(labelOf(x, r), completeness(x, contents.getOrDefault(x.getId(), Content.EMPTY), r));
        }
        batch.orThrow();
        for (Recipe x : targets) {
            if (x.getStatus() == DataStatus.ACTIVE) {
                continue;
            }
            Content content = contents.getOrDefault(x.getId(), Content.EMPTY);
            // 工序参数、设备型号可能在保存之后改过，启用时按现在的数据再检查一遍
            checkContent(x, content, r);
            checkActivatable(x, content, r);
            changeStatus(x, DataStatus.ACTIVE, r);
        }
    }

    @Transactional
    void deactivate(List<Long> ids) {
        Refs r = refs();
        for (Long id : ids.stream().distinct().toList()) {
            Recipe x = load(id);
            if (x.getStatus() != DataStatus.INACTIVE) {
                changeStatus(x, x.getStatus().deactivate(), r);
            }
        }
    }

    // ---------- 入参整理 ----------

    /** 入参转成内部模型：按类型只留用得到的部分；去掉什么都没填的参数行；按参数类型、工步类型清掉用不到的字段。 */
    private Content content(RecipeType type, List<RecipeParamInput> paramInputs,
                            List<RecipeMaterialInput> materialInputs, List<MixingStepInput> mixingInputs,
                            List<FormationStepInput> formationInputs) {
        Map<Long, ParamRef> params = refs.params();
        List<Param> ps = new ArrayList<>();
        for (RecipeParamInput i : paramInputs == null ? List.<RecipeParamInput>of() : paramInputs) {
            ParamRef p = params.get(i.paramId());
            if (p == null) {
                throw new BusinessException("masterdata.process.paramNotFound", String.valueOf(i.paramId()));
            }
            boolean number = p.number();
            boolean setting = p.setting();
            Param param = new Param(i.paramId(), number && setting ? plain(i.target()) : null,
                    number ? plain(i.lowerLimit()) : null, number ? plain(i.upperLimit()) : null,
                    !number && setting ? blankToNull(i.targetText()) : null, blankToNull(i.remark()));
            if (param.target() != null || param.lowerLimit() != null || param.upperLimit() != null
                    || param.targetText() != null || param.remark() != null) {
                ps.add(param);
            }
        }
        List<Mat> mats = new ArrayList<>();
        List<Mix> mixing = new ArrayList<>();
        if (type == RecipeType.MIXING) {
            for (RecipeMaterialInput i : materialInputs == null ? List.<RecipeMaterialInput>of() : materialInputs) {
                boolean solvent = i.kind() == MaterialKind.SOLVENT;
                mats.add(new Mat(i.materialId(), i.kind(), solvent ? null : plain(i.dryRatio()),
                        solvent ? null : plain(i.solidContent()), blankToNull(i.remark())));
            }
            for (MixingStepInput i : mixingInputs == null ? List.<MixingStepInput>of() : mixingInputs) {
                boolean feeds = i.action().feeds();
                mixing.add(new Mix(i.action(), feeds ? i.materialId() : null, feeds ? plain(i.feedPercent()) : null,
                        feeds ? plain(i.feedTolerance()) : null, plain(i.durationMin()), plain(i.durationTol()),
                        plain(i.revolutionRpm()), plain(i.revolutionTol()), plain(i.dispersionRpm()),
                        plain(i.dispersionTol()), plain(i.temperatureC()), plain(i.temperatureTol()),
                        plain(i.vacuumKpa()), plain(i.vacuumTol()), blankToNull(i.remark())));
            }
        }
        List<Form> formation = new ArrayList<>();
        if (type == RecipeType.FORMATION) {
            for (FormationStepInput i : formationInputs == null ? List.<FormationStepInput>of() : formationInputs) {
                formation.add(form(i));
            }
        }
        return new Content(ps, mats, mixing, formation);
    }

    /** 按工步类型清掉用不到的字段 */
    private static Form form(FormationStepInput i) {
        FormationStepType t = i.stepType();
        boolean current = t == FormationStepType.CC_CHARGE || t == FormationStepType.CC_DISCHARGE
                || t == FormationStepType.CCCV_CHARGE;
        boolean voltage = t == FormationStepType.CV_CHARGE || t == FormationStepType.CCCV_CHARGE;
        boolean cutoffVoltage = t == FormationStepType.CC_CHARGE || t == FormationStepType.CC_DISCHARGE;
        boolean cutoffCurrent = voltage;
        boolean rest = t == FormationStepType.REST;
        return new Form(t, current ? plain(i.currentA()) : null, voltage ? plain(i.voltageV()) : null,
                plain(i.durationMin()), cutoffVoltage ? plain(i.cutoffVoltageV()) : null,
                cutoffCurrent ? plain(i.cutoffCurrentA()) : null, rest ? null : plain(i.cutoffCapacityAh()),
                plain(i.temperatureC()), Boolean.TRUE.equals(i.capacityStep()), blankToNull(i.remark()));
    }

    // ---------- 规则 ----------

    /** 引用的数据（一次取回，规则检查和组装出参共用） */
    private record Refs(Map<Long, MaterialRef> materials, Map<Long, OperationRef> operations,
                        Map<Long, ParamRef> params, Map<Long, ModelRef> models) {
    }

    private Refs refs() {
        return new Refs(refs.materials(), refs.operations(), refs.params(), refs.models());
    }

    /** 保存时检查（草稿也要对）。 */
    private void checkContent(Recipe x, Content c, Refs r) {
        MaterialRef product = r.materials().get(x.getMaterialId());
        if (product == null || !"PRODUCT".equals(product.type())) {
            throw new BusinessException("masterdata.process.productNotFound", String.valueOf(x.getMaterialId()));
        }
        OperationRef op = r.operations().get(x.getOperationId());
        if (op == null) {
            throw new BusinessException("masterdata.process.operationNotFound", String.valueOf(x.getOperationId()));
        }
        if (x.getEquipmentModelId() != null) {
            ModelRef model = r.models().get(x.getEquipmentModelId());
            if (model == null) {
                throw new BusinessException("masterdata.recipe.modelNotFound",
                        String.valueOf(x.getEquipmentModelId()));
            }
            if (!model.operationIds().contains(x.getOperationId())) {
                throw new BusinessException("masterdata.recipe.modelOperationMismatch", model.code(), op.code());
            }
        }
        checkSiblings(x);
        Set<Long> seen = new HashSet<>();
        for (Param p : c.params()) {
            ParamRef ref = r.params().get(p.paramId());
            if (!ref.forRecipe() || ref.operationId() != x.getOperationId()) {
                throw new BusinessException("masterdata.recipe.paramNotAllowed", ref.code(), op.code());
            }
            if (!seen.add(p.paramId())) {
                throw new BusinessException("masterdata.process.paramDuplicated", ref.code());
            }
            if (!ProcessRefs.rangeValid(p.lowerLimit(), p.target(), p.upperLimit())) {
                throw new BusinessException("masterdata.process.rangeInvalid", ref.code());
            }
            if ("BOOLEAN".equals(ref.dataType()) && p.targetText() != null
                    && !Set.of("true", "false").contains(p.targetText())) {
                throw new BusinessException("masterdata.process.booleanInvalid", ref.code());
            }
        }
        Set<Long> materials = new HashSet<>();
        int solvents = 0;
        for (Mat m : c.materials()) {
            MaterialRef ref = r.materials().get(m.materialId());
            if (ref == null) {
                throw new BusinessException("masterdata.recipe.materialNotFound", String.valueOf(m.materialId()));
            }
            if (m.materialId() == x.getMaterialId()) {
                throw new BusinessException("masterdata.recipe.selfReference", ref.code());
            }
            if (!materials.add(m.materialId())) {
                throw new BusinessException("masterdata.recipe.materialDuplicated", ref.code());
            }
            if (m.kind() == MaterialKind.SOLVENT && ++solvents > 1) {
                throw new BusinessException("masterdata.recipe.solventDuplicated");
            }
        }
        for (int i = 0; i < c.mixing().size(); i++) {
            Mix s = c.mixing().get(i);
            if (s.materialId() != null && !materials.contains(s.materialId())) {
                MaterialRef ref = r.materials().get(s.materialId());
                throw new BusinessException("masterdata.recipe.stepMaterialNotInRecipe", i + 1,
                        ref == null ? String.valueOf(s.materialId()) : ref.code());
            }
        }
        int capacitySteps = 0;
        for (int i = 0; i < c.formation().size(); i++) {
            Form f = c.formation().get(i);
            if (f.capacityStep() && (f.type() != FormationStepType.CC_DISCHARGE || ++capacitySteps > 1)) {
                throw new BusinessException("masterdata.recipe.capacityStepInvalid", i + 1);
            }
        }
    }

    /** 同一产品 + 工序 + 型号：版本号不重复；各版本类型要一样。 */
    private void checkSiblings(Recipe x) {
        List<Recipe> siblings = siblings(x);
        for (Recipe s : siblings) {
            if (s.getId().equals(x.getId())) {
                continue;
            }
            if (s.getRevision().equals(x.getRevision())) {
                throw BusinessException.conflict("masterdata.process.revisionDuplicated", x.getRevision());
            }
            if (s.getRecipeType() != x.getRecipeType()) {
                throw BusinessException.conflict("masterdata.recipe.typeConflict", s.getRevision());
            }
        }
    }

    private List<Recipe> siblings(Recipe x) {
        return mapper.selectList(Wrappers.<Recipe>lambdaQuery()
                .eq(Recipe::getMaterialId, x.getMaterialId()).eq(Recipe::getOperationId, x.getOperationId())
                .eq(x.getEquipmentModelId() != null, Recipe::getEquipmentModelId, x.getEquipmentModelId())
                .isNull(x.getEquipmentModelId() == null, Recipe::getEquipmentModelId));
    }

    /** 启用前必填（各类型不同），见类注释。 */
    private static Completeness completeness(Recipe x, Content c, Refs r) {
        Completeness check = Completeness.check()
                .require("effectiveDate", "masterdata.recipe.field.effectiveDate", x.getEffectiveDate());
        boolean settingMissing = c.params().stream().anyMatch(p -> {
            ParamRef ref = r.params().get(p.paramId());
            return ref != null && ref.setting() && (ref.number()
                    ? p.target() == null && p.lowerLimit() == null && p.upperLimit() == null
                    : p.targetText() == null);
        });
        require(check, "settingTarget", !settingMissing);
        switch (x.getRecipeType()) {
            case PARAMETER -> require(check, "params", !c.params().isEmpty());
            case MIXING -> {
                require(check, "materials", !c.materials().isEmpty());
                require(check, "targetSolidContent", x.getTargetSolidContent() != null);
                List<Mat> solids = c.materials().stream().filter(m -> m.kind() != MaterialKind.SOLVENT).toList();
                boolean ratios = solids.stream().allMatch(m -> m.dryRatio() != null);
                require(check, "dryRatio", ratios);
                if (ratios && !solids.isEmpty()) {
                    BigDecimal total = solids.stream().map(Mat::dryRatio).reduce(BigDecimal.ZERO, BigDecimal::add);
                    require(check, "dryRatioTotal", total.subtract(HUNDRED).abs().compareTo(TOLERANCE) <= 0);
                    Map<Long, BigDecimal> wet = wetRatios(x.getTargetSolidContent(), c.materials());
                    BigDecimal solvent = solventRatio(x.getTargetSolidContent(), c.materials());
                    boolean hasSolvent = c.materials().stream().anyMatch(m -> m.kind() == MaterialKind.SOLVENT);
                    if (!wet.isEmpty() && solvent != null) {
                        require(check, "solventRatio", hasSolvent ? solvent.signum() >= 0
                                : solvent.abs().compareTo(TOLERANCE) <= 0);
                    }
                }
                require(check, "stepValues", c.mixing().stream().allMatch(RecipeService::mixingComplete));
                require(check, "feedTotal", feedComplete(c));
            }
            case FORMATION -> {
                require(check, "formationSteps", !c.formation().isEmpty() || x.getEquipmentRecipeCode() != null);
                require(check, "stepValues", c.formation().stream().allMatch(RecipeService::formationComplete));
            }
        }
        return check;
    }

    private static void require(Completeness check, String field, boolean ok) {
        check.require(field, "masterdata.recipe.field." + field, ok ? Boolean.TRUE : null);
    }

    private static boolean mixingComplete(Mix s) {
        return switch (s.action()) {
            case FEED -> s.materialId() != null && s.feedPercent() != null;
            case FEED_MIX -> s.materialId() != null && s.feedPercent() != null && s.durationMin() != null;
            case MIX, VACUUM, REST -> s.durationMin() != null;
        };
    }

    /** 有投料工步时：配比里的每个物料，各步投料比例合计 100 */
    private static boolean feedComplete(Content c) {
        if (c.mixing().stream().noneMatch(s -> s.action().feeds())) {
            return true;
        }
        Map<Long, BigDecimal> totals = new HashMap<>();
        for (Mix s : c.mixing()) {
            if (s.materialId() != null && s.feedPercent() != null) {
                totals.merge(s.materialId(), s.feedPercent(), BigDecimal::add);
            }
        }
        return c.materials().stream().allMatch(m -> {
            BigDecimal total = totals.get(m.materialId());
            return total != null && total.subtract(HUNDRED).abs().compareTo(TOLERANCE) <= 0;
        });
    }

    private static boolean formationComplete(Form f) {
        boolean cutoffTimeOrCapacity = f.durationMin() != null || f.cutoffCapacityAh() != null;
        return switch (f.type()) {
            case REST -> f.durationMin() != null;
            case CC_CHARGE, CC_DISCHARGE -> f.currentA() != null && (cutoffTimeOrCapacity || f.cutoffVoltageV() != null);
            case CV_CHARGE -> f.voltageV() != null && (cutoffTimeOrCapacity || f.cutoffCurrentA() != null);
            case CCCV_CHARGE -> f.currentA() != null && f.voltageV() != null
                    && (cutoffTimeOrCapacity || f.cutoffCurrentA() != null);
        };
    }

    /** 启用时：产品、工序、设备型号、物料都要是启用的。 */
    private static void checkActivatable(Recipe x, Content c, Refs r) {
        MaterialRef product = r.materials().get(x.getMaterialId());
        if (product.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.process.productNotActive", product.code());
        }
        OperationRef op = r.operations().get(x.getOperationId());
        if (op.status() != DataStatus.ACTIVE) {
            throw new BusinessException("masterdata.process.operationNotActive", op.code());
        }
        if (x.getEquipmentModelId() != null) {
            ModelRef model = r.models().get(x.getEquipmentModelId());
            if (model.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.recipe.modelNotActive", model.code());
            }
        }
        for (Mat m : c.materials()) {
            MaterialRef ref = r.materials().get(m.materialId());
            if (ref.status() != DataStatus.ACTIVE) {
                throw new BusinessException("masterdata.recipe.materialNotActive", ref.code());
            }
        }
    }

    // ---------- 匀浆制胶的计算 ----------

    /** 非溶剂物料的加入量 % = 干料配比 × 目标固含量 ÷ 物料固含量（不填按 100）；算不出来的不放进结果 */
    private static Map<Long, BigDecimal> wetRatios(BigDecimal targetSolid, List<Mat> materials) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        if (targetSolid == null) {
            return result;
        }
        for (Mat m : materials) {
            if (m.kind() == MaterialKind.SOLVENT || m.dryRatio() == null) {
                continue;
            }
            BigDecimal solid = m.solidContent() == null ? HUNDRED : m.solidContent();
            result.put(m.materialId(), round(m.dryRatio().multiply(targetSolid).divide(solid, MathContext.DECIMAL64)));
        }
        return result;
    }

    /** 溶剂加入量 % = 100 − 其他物料的加入量；有物料算不出来时为空 */
    private static BigDecimal solventRatio(BigDecimal targetSolid, List<Mat> materials) {
        List<Mat> solids = materials.stream().filter(m -> m.kind() != MaterialKind.SOLVENT).toList();
        Map<Long, BigDecimal> wet = wetRatios(targetSolid, materials);
        if (solids.isEmpty() || wet.size() != solids.size()) {
            return null;
        }
        return round(HUNDRED.subtract(wet.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    private static BigDecimal round(BigDecimal value) {
        return plain(value.setScale(4, RoundingMode.HALF_UP));
    }

    private static Set<Long> currentIds(List<Recipe> all) {
        return ProcessRefs.currentIds(all,
                x -> x.getMaterialId() + "/" + x.getOperationId() + "/" + x.getEquipmentModelId(),
                Recipe::getStatus, Recipe::getEffectiveDate, Recipe::getCreatedAt, Recipe::getId);
    }

    // ---------- 子表读写 ----------

    private void deleteContent(long id) {
        for (String table : List.of("recipe_param", "recipe_material", "recipe_mixing_step", "recipe_formation_step")) {
            jdbc.sql("delete from masterdata." + table + " where recipe_id = :id").param("id", id).update();
        }
    }

    private void saveContent(long id, Content c) {
        for (int i = 0; i < c.params().size(); i++) {
            Param p = c.params().get(i);
            jdbc.sql("""
                            insert into masterdata.recipe_param (recipe_id, param_id, target, lower_limit, upper_limit,
                                target_text, remark, sort_order)
                            values (:recipe, :param, :target, :lower, :upper, :text, :remark, :sort)""")
                    .param("recipe", id).param("param", p.paramId()).param("target", p.target())
                    .param("lower", p.lowerLimit()).param("upper", p.upperLimit()).param("text", p.targetText())
                    .param("remark", p.remark())
                    .param("sort", i).update();
        }
        for (int i = 0; i < c.materials().size(); i++) {
            Mat m = c.materials().get(i);
            jdbc.sql("""
                            insert into masterdata.recipe_material (recipe_id, line_no, material_id, kind, dry_ratio,
                                solid_content, remark)
                            values (:recipe, :line, :material, :kind, :dry, :solid, :remark)""")
                    .param("recipe", id).param("line", (i + 1) * 10).param("material", m.materialId())
                    .param("kind", m.kind().name()).param("dry", m.dryRatio()).param("solid", m.solidContent())
                    .param("remark", m.remark()).update();
        }
        for (int i = 0; i < c.mixing().size(); i++) {
            Mix s = c.mixing().get(i);
            jdbc.sql("""
                            insert into masterdata.recipe_mixing_step (recipe_id, step_no, action, material_id,
                                feed_percent, feed_tolerance, duration_min, duration_tol, revolution_rpm,
                                revolution_tol, dispersion_rpm, dispersion_tol, temperature_c, temperature_tol,
                                vacuum_kpa, vacuum_tol, remark)
                            values (:recipe, :step, :action, :material, :feed, :feedTol, :duration, :durationTol,
                                :revolution, :revolutionTol, :dispersion, :dispersionTol, :temperature,
                                :temperatureTol, :vacuum, :vacuumTol, :remark)""")
                    .param("recipe", id).param("step", i + 1).param("action", s.action().name())
                    .param("material", s.materialId()).param("feed", s.feedPercent())
                    .param("feedTol", s.feedTolerance()).param("duration", s.durationMin())
                    .param("durationTol", s.durationTol()).param("revolution", s.revolutionRpm())
                    .param("revolutionTol", s.revolutionTol()).param("dispersion", s.dispersionRpm())
                    .param("dispersionTol", s.dispersionTol()).param("temperature", s.temperatureC())
                    .param("temperatureTol", s.temperatureTol()).param("vacuum", s.vacuumKpa())
                    .param("vacuumTol", s.vacuumTol()).param("remark", s.remark()).update();
        }
        for (int i = 0; i < c.formation().size(); i++) {
            Form f = c.formation().get(i);
            jdbc.sql("""
                            insert into masterdata.recipe_formation_step (recipe_id, step_no, step_type, current_a,
                                voltage_v, duration_min, cutoff_voltage_v, cutoff_current_a, cutoff_capacity_ah,
                                temperature_c, capacity_step, remark)
                            values (:recipe, :step, :type, :current, :voltage, :duration, :cutoffVoltage,
                                :cutoffCurrent, :cutoffCapacity, :temperature, :capacity, :remark)""")
                    .param("recipe", id).param("step", i + 1).param("type", f.type().name())
                    .param("current", f.currentA()).param("voltage", f.voltageV())
                    .param("duration", f.durationMin()).param("cutoffVoltage", f.cutoffVoltageV())
                    .param("cutoffCurrent", f.cutoffCurrentA()).param("cutoffCapacity", f.cutoffCapacityAh())
                    .param("temperature", f.temperatureC()).param("capacity", f.capacityStep())
                    .param("remark", f.remark()).update();
        }
    }

    /** recipeId 为空时取全部 */
    private Map<Long, Content> loadContent(Long recipeId) {
        Map<Long, List<Param>> params = new HashMap<>();
        jdbc.sql("""
                        select recipe_id, param_id, target, lower_limit, upper_limit, target_text, remark
                        from masterdata.recipe_param where (cast(:id as bigint) is null or recipe_id = :id)
                        order by recipe_id, sort_order""")
                .param("id", recipeId)
                .query((rs, i) -> params.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Param(
                        rs.getLong(2), plain(rs.getBigDecimal(3)), plain(rs.getBigDecimal(4)),
                        plain(rs.getBigDecimal(5)), rs.getString(6), rs.getString(7))))
                .list();
        Map<Long, List<Mat>> materials = new HashMap<>();
        jdbc.sql("""
                        select recipe_id, material_id, kind, dry_ratio, solid_content, remark
                        from masterdata.recipe_material where (cast(:id as bigint) is null or recipe_id = :id)
                        order by recipe_id, line_no""")
                .param("id", recipeId)
                .query((rs, i) -> materials.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Mat(
                        rs.getLong(2), MaterialKind.valueOf(rs.getString(3)), plain(rs.getBigDecimal(4)),
                        plain(rs.getBigDecimal(5)), rs.getString(6))))
                .list();
        Map<Long, List<Mix>> mixing = new HashMap<>();
        jdbc.sql("""
                        select recipe_id, action, material_id, feed_percent, feed_tolerance, duration_min,
                               duration_tol, revolution_rpm, revolution_tol, dispersion_rpm, dispersion_tol,
                               temperature_c, temperature_tol, vacuum_kpa, vacuum_tol, remark
                        from masterdata.recipe_mixing_step where (cast(:id as bigint) is null or recipe_id = :id)
                        order by recipe_id, step_no""")
                .param("id", recipeId)
                .query((rs, i) -> mixing.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Mix(
                        MixingAction.valueOf(rs.getString(2)), (Long) rs.getObject(3), plain(rs.getBigDecimal(4)),
                        plain(rs.getBigDecimal(5)), plain(rs.getBigDecimal(6)), plain(rs.getBigDecimal(7)),
                        plain(rs.getBigDecimal(8)), plain(rs.getBigDecimal(9)), plain(rs.getBigDecimal(10)),
                        plain(rs.getBigDecimal(11)), plain(rs.getBigDecimal(12)), plain(rs.getBigDecimal(13)),
                        plain(rs.getBigDecimal(14)), plain(rs.getBigDecimal(15)), rs.getString(16))))
                .list();
        Map<Long, List<Form>> formation = new HashMap<>();
        jdbc.sql("""
                        select recipe_id, step_type, current_a, voltage_v, duration_min, cutoff_voltage_v,
                               cutoff_current_a, cutoff_capacity_ah, temperature_c, capacity_step, remark
                        from masterdata.recipe_formation_step where (cast(:id as bigint) is null or recipe_id = :id)
                        order by recipe_id, step_no""")
                .param("id", recipeId)
                .query((rs, i) -> formation.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new Form(
                        FormationStepType.valueOf(rs.getString(2)), plain(rs.getBigDecimal(3)),
                        plain(rs.getBigDecimal(4)), plain(rs.getBigDecimal(5)), plain(rs.getBigDecimal(6)),
                        plain(rs.getBigDecimal(7)), plain(rs.getBigDecimal(8)), plain(rs.getBigDecimal(9)),
                        rs.getBoolean(10), rs.getString(11))))
                .list();
        Set<Long> ids = new HashSet<>();
        ids.addAll(params.keySet());
        ids.addAll(materials.keySet());
        ids.addAll(mixing.keySet());
        ids.addAll(formation.keySet());
        Map<Long, Content> result = new HashMap<>();
        for (Long id : ids) {
            result.put(id, new Content(params.getOrDefault(id, List.of()), materials.getOrDefault(id, List.of()),
                    mixing.getOrDefault(id, List.of()), formation.getOrDefault(id, List.of())));
        }
        return result;
    }

    // ---------- 内部 ----------

    private void insert(Recipe x) {
        try {
            mapper.insert(x);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("masterdata.process.revisionDuplicated", x.getRevision());
        }
    }

    private void changeStatus(Recipe x, DataStatus next, Refs r) {
        DataStatus before = x.getStatus();
        x.setStatus(next);
        if (mapper.updateById(x) == 0) {
            throw BusinessException.staleVersion();
        }
        audit.record(ENTITY, x.getId(), AuditLog.UPDATE, labelOf(x, r),
                Map.of("before", Map.of("status", before), "after", Map.of("status", next)));
    }

    private Recipe load(long id) {
        Recipe x = mapper.selectById(id);
        if (x == null) {
            throw BusinessException.notFound("masterdata.recipe.notFound", String.valueOf(id));
        }
        return x;
    }

    private static void apply(Recipe x, Long modelId, String revision, LocalDate effectiveDate,
                              String equipmentRecipeCode, BigDecimal targetSolidContent, String remark,
                              Map<String, Object> ext) {
        x.setEquipmentModelId(modelId);
        x.setRevision(revision.strip());
        x.setEffectiveDate(effectiveDate);
        x.setEquipmentRecipeCode(blankToNull(equipmentRecipeCode));
        x.setTargetSolidContent(x.getRecipeType() == RecipeType.MIXING ? plain(targetSolidContent) : null);
        x.setRemark(blankToNull(remark));
        x.setExt(ext == null ? Map.of() : ext);
    }

    private RecipeView fullView(Recipe x) {
        boolean current = currentIds(siblings(x)).contains(x.getId());
        Refs r = refs();
        List<Long> specials = refs.currentStandardSpecials(x.getMaterialId()).orElseGet(() ->
                r.params().values().stream().filter(ParamRef::special).map(ParamRef::id).toList());
        RecipeView v = view(x, loadContent(x.getId()).getOrDefault(x.getId(), Content.EMPTY), r, current, true);
        return withSpecials(v, specials);
    }

    private static RecipeView withSpecials(RecipeView v, List<Long> specials) {
        return new RecipeView(v.id(), v.recipeType(), v.materialId(), v.materialCode(), v.materialName(),
                v.operationId(), v.operationCode(), v.operationNames(), v.equipmentModelId(), v.equipmentModelCode(),
                v.equipmentModelName(), v.revision(), v.effectiveDate(), v.equipmentRecipeCode(),
                v.targetSolidContent(), v.status(), v.current(), v.missing(), v.contentCount(), v.params(),
                v.materials(), v.mixingSteps(), v.formationSteps(), v.solventRatio(), specials, v.remark(), v.ext(),
                v.version(), v.updatedBy(), v.updatedAt());
    }

    private static RecipeView view(Recipe x, Content c, Refs r, boolean current, boolean withContent) {
        MaterialRef m = r.materials().get(x.getMaterialId());
        OperationRef op = r.operations().get(x.getOperationId());
        ModelRef model = x.getEquipmentModelId() == null ? null : r.models().get(x.getEquipmentModelId());
        List<RecipeParamView> params = List.of();
        List<RecipeMaterialView> materials = List.of();
        List<MixingStepView> mixing = List.of();
        List<FormationStepView> formation = List.of();
        BigDecimal solvent = x.getRecipeType() == RecipeType.MIXING
                ? solventRatio(x.getTargetSolidContent(), c.materials()) : null;
        if (withContent) {
            params = c.params().stream().map(p -> new RecipeParamView(p.paramId(), p.target(), p.lowerLimit(),
                    p.upperLimit(), p.targetText(), p.remark())).toList();
            Map<Long, BigDecimal> wet = wetRatios(x.getTargetSolidContent(), c.materials());
            List<RecipeMaterialView> mats = new ArrayList<>();
            for (int i = 0; i < c.materials().size(); i++) {
                Mat mat = c.materials().get(i);
                MaterialRef ref = r.materials().get(mat.materialId());
                mats.add(new RecipeMaterialView((i + 1) * 10, mat.materialId(), ref == null ? null : ref.code(),
                        ref == null ? null : ref.name(), ref == null ? null : ref.status(), mat.kind(),
                        mat.dryRatio(), mat.solidContent(),
                        mat.kind() == MaterialKind.SOLVENT ? solvent : wet.get(mat.materialId()), mat.remark()));
            }
            materials = mats;
            List<MixingStepView> mix = new ArrayList<>();
            for (int i = 0; i < c.mixing().size(); i++) {
                Mix s = c.mixing().get(i);
                MaterialRef ref = s.materialId() == null ? null : r.materials().get(s.materialId());
                mix.add(new MixingStepView(i + 1, s.action(), s.materialId(), ref == null ? null : ref.code(),
                        s.feedPercent(), s.feedTolerance(), s.durationMin(), s.durationTol(), s.revolutionRpm(),
                        s.revolutionTol(), s.dispersionRpm(), s.dispersionTol(), s.temperatureC(),
                        s.temperatureTol(), s.vacuumKpa(), s.vacuumTol(), s.remark()));
            }
            mixing = mix;
            List<FormationStepView> form = new ArrayList<>();
            for (int i = 0; i < c.formation().size(); i++) {
                Form f = c.formation().get(i);
                form.add(new FormationStepView(i + 1, f.type(), f.currentA(), f.voltageV(), f.durationMin(),
                        f.cutoffVoltageV(), f.cutoffCurrentA(), f.cutoffCapacityAh(), f.temperatureC(),
                        f.capacityStep(), f.remark()));
            }
            formation = form;
        }
        return new RecipeView(x.getId(), x.getRecipeType(), x.getMaterialId(), m == null ? null : m.code(),
                m == null ? null : m.name(), x.getOperationId(), op == null ? null : op.code(),
                op == null ? Map.of() : op.names(), x.getEquipmentModelId(), model == null ? null : model.code(),
                model == null ? null : model.name(), x.getRevision(), x.getEffectiveDate(),
                x.getEquipmentRecipeCode(), x.getTargetSolidContent(), x.getStatus(), current,
                completeness(x, c, r).missingFields(), c.size(), params, materials, mixing, formation, solvent, List.of(),
                x.getRemark(), x.getExt(), x.getVersion(), x.getUpdatedBy(), x.getUpdatedAt());
    }

    private static String label(RecipeView v) {
        return v.materialCode() + "/" + v.operationCode()
                + (v.equipmentModelCode() == null ? "" : "/" + v.equipmentModelCode()) + "/" + v.revision();
    }

    private static String labelOf(Recipe x, Refs r) {
        MaterialRef m = r.materials().get(x.getMaterialId());
        OperationRef op = r.operations().get(x.getOperationId());
        ModelRef model = x.getEquipmentModelId() == null ? null : r.models().get(x.getEquipmentModelId());
        return (m == null ? String.valueOf(x.getMaterialId()) : m.code()) + "/"
                + (op == null ? String.valueOf(x.getOperationId()) : op.code())
                + (model == null ? "" : "/" + model.code()) + "/" + x.getRevision();
    }
}
