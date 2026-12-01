# 第十一阶段 11-2 批次2：积分资金业务接入设计

> 状态：设计稿，未实施。
> 范围：支付抵扣、准备金预留/释放、确认收货结算、退款返还/扣回、24 小时积分发放、平台现金流水与对账。
> 约束：不修改 Java/Vue/JS/Mapper XML/SQL；不执行迁移；不连接数据库；不改变 11-1 v1.2 已确认业务规则。
> 代码基线：2026-11-26 工作区现状。

---

## 1. 结论摘要

1. 当前支付、结算、退款只维护 `platform_account.balance`，**均未维护 `held_amount`、`reserved_amount`**，也未接入积分账户、积分流水和补贴台账。
2. 当前退款按 `order_item.amount`（原始成交金额）退款；批次2必须改为按 `order_item.cash_pay_amount`（实付现金）退款，否则会把平台补贴的积分抵扣金额也退给买家。
3. `PlatformReserveService` 当前无任何调用方，且其预留/释放 SQL 同时修改 `balance`、`held_amount`、`reserved_amount`；接入时必须避免与支付/结算重复加减现金。
4. `Order`、`MerchantOrder`、`OrderItem` 实体尚未包含积分字段，SQL 已新增列但实体未映射。
5. 当前支付与退款审核的加锁顺序存在潜在死锁：支付先锁钱包/平台、最后更新订单；退款审核先锁订单/子订单、再锁钱包/平台。
6. 现有 `AutoConfirmScheduler` 只负责 7 天自动确认收货，**不存在 24 小时积分发放任务**。
7. 正常支付抵扣必须先校验买家可用积分充足，积分不足拒绝支付；负积分余额只允许出现在退款扣回已发放积分的场景。0.01 元现金限制是**整单规则**，不要求每个明细都保留 0.01 元。

---

## 2. 现有代码调用链与实际位置

### 2.1 支付

`OrderController` → `OrderService.payOrder`（约第 700–860 行）：

1. 校验订单归属与状态；
2. `walletService.lockWallet(buyerId)` 锁买家钱包；
3. `walletService.deductBalance(buyerId, payAmount)` 扣款；
4. `platformAccountMapper.selectByIdForUpdate(1L)` 锁平台账户；
5. `platformAccountMapper.addBalance(1L, payAmount)`；
6. `walletRecordMapper.insert` 写买家钱包流水；
7. `platformFlowMapper.insert` 写平台流水，`amount = +payAmount`，`record_type = ORDER_PAYMENT`；
8. `orderMapper.payPendingOrder(...)` 条件更新订单为 `PAID`；
9. `merchantOrderMapper.markPaidByOrderId(...)` 更新子订单为 `PAID`；
10. 更新商品销量。

现状缺口：没有积分抵扣、没有 `held_amount`、没有 `reserved_amount`、没有补贴台账、平台流水金额使用整单 `totalAmount` 而非实付现金。

### 2.2 确认收货与结算

`MerchantOrderController` / `AutoConfirmScheduler` → `MerchantOrderService.confirmReceipt`（约第 285–334 行）：

1. 锁子订单；
2. 校验归属、状态、完成时间；
3. `merchantOrderMapper.confirmReceipt(...)` 条件更新 `PAID → COMPLETED`；
4. `settlementService.settleMerchantOrder(...)` 同一事务内结算。

`SettlementService.settleMerchantOrder`（约第 84–270 行）：

1. 锁商家钱包；
2. 锁平台账户；
3. `platformAccountMapper.deductBalance(1L, totalSellerAmount)`；
4. 逐明细插入 `settlement_record`；
5. 逐明细写平台流水 `amount = -sellerAmount`，`record_type = MERCHANT_SETTLEMENT`；
6. 商家钱包加款并写钱包流水。

手续费计算（约第 300–316 行）：

```java
BigDecimal feeAmount = itemAmount.multiply(feeRate)
        .setScale(2, RoundingMode.HALF_UP);
BigDecimal sellerAmount = itemAmount.subtract(feeAmount);
```

现状缺口：没有释放 `held_amount`、没有释放 `reserved_amount`、没有更新补贴台账、没有积分结算快照。

### 2.3 七 天自动确认

`AutoConfirmScheduler.autoConfirmExpiredMerchantOrders`（第 55–116 行）：

- 按子订单 ID 游标扫描 `PAID` 且超过 7 天的子订单；
- 逐条调用 `merchantOrderService.autoConfirmReceipt(merchantOrderId)`；
- 与手动确认共用同一结算逻辑；
- 单条失败只记录日志，不中断批次。

### 2.4 退款

`ReturnService.applyReturn`（约第 124–226 行）：

- 仅允许 `COMPLETED` 子订单；
- 24 小时窗口从 `merchant_order.completed_at` 起算；
- 同一明细只允许一条退货申请；
- 插入 `return_request`，初始 `PENDING`。

`ReturnService.auditReturn`（约第 240–344 行）：

1. `returnRequestMapper.selectByIdForUpdate` 锁退货申请；
2. 读取 `order_item`、`merchant_order`；
3. `orderMapper.selectByIdForUpdate` 锁主订单；
4. `merchantOrderMapper.selectByIdForUpdate` 锁子订单；
5. `returnRequestMapper.auditPending(...)` 条件更新 `PENDING → APPROVED/REJECTED`；
6. 审核通过调用 `refundAndReverse(...)`；
7. `syncOrderStatus(...)` 按明细汇总结果更新子订单/主订单状态。

`ReturnService.refundAndReverse`（约第 463–642 行）：

1. 校验结算记录存在；
2. 按用户 ID 升序锁定买家/商家钱包；
3. 锁平台账户；
4. 商家钱包扣 `sellerAmount`；
5. 平台账户 `+sellerAmount`，平台流水 `+sellerAmount`（`RETURN_CLAWBACK`）；
6. 平台账户 `-refundAmount`，平台流水 `-refundAmount`（`RETURN_REFUND`）；
7. 买家钱包 `+refundAmount`。

现状缺口：`refundAmount = orderItem.getAmount()`，不是 `cashPayAmount`；没有积分返还/扣回；没有补贴台账冲销。

### 2.5 积分与准备金

- `PointsAccountService`：账户懒创建、行锁、加减积分、流水、业务号幂等；允许负余额；**未接入支付/结算/退款**。
- `PlatformReserveService`：预留/释放、台账查询、对账；**无调用方**。
- `PointsController`：只读 `GET /points`、`GET /points/records`。

---

## 3. 平台账户三个金额字段

### 3.1 定义

| 字段 | 业务含义 | 是否现金 | 说明 |
|---|---|---|---|
| `balance` | 平台实际持有的现金总额 | 是 | 包含尚未结算给商家的托管现金 |
| `held_amount` | 已收买家现金中尚未结算给商家的部分 | 是（属于 `balance` 的子集） | 托管负债，不是额外现金 |
| `reserved_amount` | 平台为积分抵扣预留的自有资金 | 否 | 只是 `balance` 的可用性约束，不是独立现金 |

可用金额：

```
free_amount = balance - held_amount - reserved_amount
```

### 3.2 各操作金额变化

记：

- `A_i`：明细原始成交金额；
- `D_i`：明细分摊积分抵扣金额；
- `C_i = A_i - D_i`：明细实付现金；
- `S_i = A_i - fee_i`：明细商家结算金额；
- `fee_i`：平台手续费。

| 操作 | `balance` | `held_amount` | `reserved_amount` | `free_amount` 变化 |
|---|---|---|---|---|
| 支付 | `+ΣC_i` | `+ΣC_i` | `+ΣD_i` | `-ΣD_i` |
| 结算 | `-ΣS_i` | `-ΣC_i` | `-ΣD_i` | `+Σfee_i` |
| 退款（已完成明细） | `+S_i - C_i` | `0` | `0` | `+S_i - C_i` |
| 积分发放/扣回 | `0` | `0` | `0` | `0` |

推导：

- 支付后：平台收到现金 `ΣC`，其中全部处于托管；同时预留 `ΣD` 的自有资金。
- 结算后：平台支付商家 `ΣS`，释放托管 `ΣC` 与预留 `ΣD`；平台净收益为 `Σfee - ΣD`。
- 退款后：平台收回商家款 `S_i`，退买家 `C_i`；该明细全生命周期净额为 0。

### 3.3 迁移恢复写入后的持续维护

批次2必须让现有主链路持续维护 `held_amount`：

- **支付**：`held_amount += C_i`；
- **结算**：`held_amount -= C_i`；
- **退款**：仅允许 `COMPLETED` 明细退款，此时 `held_amount` 已在结算时释放，退款不再调整；
- 若未来允许 `PAID` 状态退款，则必须 `held_amount -= C_i`。

`reserved_amount`：

- **支付抵扣**：`reserved_amount += D_i`；
- **结算**：`reserved_amount -= D_i`；
- **退款**：仅 `COMPLETED` 明细，结算时已释放，退款不再调整，只把补贴台账标记 `REVERSED`。

**当前代码与上述设计不一致**：支付、结算、退款均未维护 `held_amount`；`PlatformReserveService` 的预留/释放会同时修改 `balance` 和 `held_amount`，若直接接入会与支付/结算重复加减现金。

---

## 4. 订单支付设计

### 4.1 抵扣分摊

输入：订单明细列表、买家使用积分 `P`（100 的整数倍）。

步骤：

1. 校验 `P > 0`、`P % 100 == 0`；
2. `D = P / 100`；
3. 校验整单现金支付：`ΣC_i = ΣA_i - D >= 0.01`；
   - **0.01 元限制是整单规则**，校验对象为整笔订单，不要求每个商品明细都保留 0.01 元；
   - 单个明细允许 `C_i = 0`，只要整单现金仍 `>= 0.01`；
   - 整单现金不足 0.01 元时拒绝支付；
4. 按 `A_i / ΣA` 比例分摊 `D_i`，保留两位小数；
5. 尾差分配给最后一个符合条件的明细；
6. `C_i = A_i - D_i`，要求 `C_i >= 0`；
7. `pointsUsed_i = 100 * D_i`；
8. 汇总校验 `ΣC_i = ΣA_i - D`、`ΣD_i = D`、`ΣpointsUsed_i = P`。

### 4.2 支付事务步骤

锁顺序：`order` → `merchant_order` → `order_item` → 买家 `wallet` → `points_account` → `platform_account` → `points_subsidy_record`。

1. `orderMapper.selectByIdForUpdate(orderId)` 锁订单；
2. 校验 `PENDING`、归属、金额；
3. **校验买家可用积分充足**：`availablePoints >= P`；不足直接拒绝支付，不允许透支；
   - 负积分余额只适用于退款时扣回已发放积分，**不适用于正常支付抵扣**；
4. 锁定买家钱包，扣 `ΣC_i`；
5. 锁定积分账户，扣 `P`，写 `points_record`（`business_no = ORDER-POINTS-{orderId}`，`points = -P`）；
6. 锁平台账户；
7. 平台原子更新：`balance += ΣC`、`held += ΣC`、`reserved += ΣD`，条件 `balance - held - reserved >= ΣD`；
8. 逐明细插入 `points_subsidy_record`（`D_i > 0`）：`status=ACCRUED`、`reserve_status=RESERVED`、`subsidy_amount=reserve_amount=D_i`、`points_used=pointsUsed_i`；
9. 写 `platform_flow`：`amount = +ΣC`，`record_type=ORDER_PAYMENT`，同时写 `balance/held/reserved` 快照；
10. 更新 `order`：`cash_pay_amount=ΣC`、`points_used=P`、`points_discount_amount=D`；
11. 更新 `merchant_order` / `order_item` 的现金、抵扣、积分字段；
12. `orderMapper.payPendingOrder(...)` 条件更新 `PENDING → PAID`；
13. `merchantOrderMapper.markPaidByOrderId(...)` 更新子订单 `PAID`。

### 4.3 幂等与并发

- 订单状态 CAS：`payPendingOrder` 影响行数为 0 即重复支付；
- `points_record.business_no` 唯一；
- `points_subsidy_record.order_item_id` 唯一；
- 钱包扣款失败/平台预留失败/积分扣减失败均抛出运行时异常，整单回滚；
- 建议给钱包支付流水增加 `business_no = ORDER-PAY-{orderId}`，由唯一索引兜底。

### 4.4 当前差异

- 当前 `payOrder` 扣 `payAmount`（整单金额），平台 `+payAmount`，平台流水 `+payAmount`；
- 批次2必须改为扣 `ΣC`、平台 `+ΣC`、流水 `+ΣC`；
- 当前未扣积分、未写补贴台账、未维护 `held/reserved`。

---

## 5. 确认收货与商家结算

### 5.1 手动与自动确认

- 手动：`MerchantOrderService.confirmReceipt`；
- 自动：`AutoConfirmScheduler.autoConfirmExpiredMerchantOrders` → `MerchantOrderService.autoConfirmReceipt`；
- 两者共用 `settleMerchantOrder`，必须保持同一事务。

### 5.2 结算步骤

建议锁顺序：`merchant_order` → `order` → `wallet`（商家）→ `platform_account` → `points_subsidy_record`。

1. `merchantOrderMapper.confirmReceipt(...)` 条件更新 `PAID → COMPLETED`；
2. 设置 `points_eligible_at = completed_at + 24h`；
3. 逐明细计算 `fee_i`、`S_i`；
4. 创建 `settlement_record`（`total_amount=A_i`、`cash_pay_amount=C_i`、`points_discount_amount=D_i`、`fee_amount`、`seller_amount`）；
5. 平台按明细原子释放：`balance -= S_i`、`held -= C_i`、`reserved -= D_i`，条件三者充足；
6. 补贴台账 `RESERVED → RELEASED`、`status=SETTLED`、回填 `release_settlement_id`；
7. 平台流水 `amount = -S_i`，`record_type=MERCHANT_SETTLEMENT`；
8. 商家钱包 `+S_i`，写钱包流水。

### 5.3 幂等

- 子订单 `PAID → COMPLETED` 条件更新；
- `settlement_record` 按 `order_item_id` 唯一；
- 补贴台账 `reserve_status='RESERVED'` 条件更新；
- 钱包流水 `business_no = MERCHANT-INCOME-{merchantOrderId}`。

### 5.4 当前差异

- 当前只扣 `totalSellerAmount`，未释放 `held/reserved`；
- 当前未写 `cash_pay_amount/points_discount_amount` 快照；
- 当前未更新补贴台账。

---

## 6. 退款设计

### 6.1 申请

申请阶段只决定“该明细积分是否需要暂缓发放”，不修改任何金额，也不会把已发放积分改回待发放。

前置条件：仅 `COMPLETED`、`merchant_order.completed_at + 24 小时` 内、同一明细一条申请；超过截止时间一律拒绝。

期限口径（保持已确认规则，不放大）：申请窗口与积分发放时点首尾相接——`completed_at + 24h` 之前允许申请，`completed_at + 24h` 之后允许发放。正常路径下，截止前提交的申请只会读到 `NONE` 或 `PENDING`。

`GRANTED` 的两种来源：

1. **24 小时边界竞态**：申请提交时已通过期限校验，但发放任务在申请锁定 `order_item` 之前先按 `NONE → GRANTED` 完成发放；申请随后读到 `GRANTED`，仍可创建，状态不再修改。
2. **PM 批准的超期特殊退款**（当前未确认，见本节末尾“待 PM 决策”）：如果未来允许超过 24 小时申请，则申请时积分通常已是 `GRANTED`。

除上述两种来源外，不存在“积分已发放后再补普通退款申请”的入口。

按明细当前 `points_grant_status` 分三种情况处理：

| 当前状态 | 申请处理 | 说明 |
|---|---|---|
| `NONE` | 条件更新 `NONE → PENDING` | 积分暂缓发放；发放任务只扫描 `NONE`，此后不再处理该明细 |
| `GRANTED` | 允许正常创建申请，状态保持 `GRANTED` | 不改成 `PENDING`；不立即扣回积分；等待商家审核结果 |
| 其他状态（`SKIPPED`、`CLAWED_BACK`、`LEGACY_EXCLUDED` 等） | 按既有状态机判断是否允许申请，不得覆盖 | 这些是终态或已处理状态，申请不得改写成 `PENDING`/`NONE` |

- 状态变更必须带条件：`UPDATE order_item SET points_grant_status='PENDING' WHERE id=? AND points_grant_status='NONE'`；影响 0 行时重新读取当前状态，按上表分支处理，禁止无条件覆盖。
- 读取到 `GRANTED` 时只插入 `return_request`，不执行任何 `points_grant_status` 更新；是否扣回由审核结果决定。
- 同一 `order_item_id` 只允许一条申请，唯一键兜底。

**待 PM 决策（不自行选择）**：是否开放“超过 24 小时窗口”的特殊退款入口。在现有已确认规则下，普通退款严格受 24 小时限制，且积分在窗口关闭时才发放，因此现有规则不允许超期申请；`GRANTED → CLAWED_BACK` 只由上述边界竞态产生。如需开放超期入口，必须另行明确：

- 申请主体：仅买家 / 买家 + 平台客服；
- 审核主体：商家 / 平台客服 / 需双方确认；
- 适用条件：超期上限（如 7 天、30 天）、是否要求凭证；
- 权限限制：是否需要管理员角色、是否禁止商家单方审批；
- 原因与备注：是否必填、长度上限；
- 接口与记录：是否复用 `POST /returns` 与 `return_request`，还是新增 `is_exception`/`exception_reason` 字段或独立表；
- 状态与流水：是否复用 `PENDING/APPROVED/REJECTED`，是否单独记录特殊退款原因。
在上述事项明确前，实现不得开放超期申请，也不得把“24 小时后申请”写成现有规则。

### 6.2 审核通过

退款金额：`R = C_i`（实付现金），不是 `A_i`。

锁顺序必须与第 10.1 节一致：`order → merchant_order → order_item → wallet(按 userId 升序) → points_account → platform_account → points_subsidy_record → return_request(最后)`。

1. 普通查询读取退货申请、订单、子订单、明细（`selectById`，**不锁 `return_request`**）；
2. 依次锁定 `order → merchant_order → order_item`；
3. 校验结算记录存在；
4. 锁定买卖双方钱包（按 userId 升序）；
5. 若有积分变动，锁定 `points_account`；
6. 锁定 `platform_account`；
7. 若有抵扣，锁定 `points_subsidy_record`；
8. **最后** `selectByIdForUpdate` 锁定 `return_request`，重新校验退货申请 `status` 仍为 `PENDING`、归属正确、明细一致；不一致立即抛异常，不执行任何资金变更；
9. 商家钱包 `-S_i`；买家钱包 `+C_i`；
10. 返还支付时使用的积分 `+pointsUsed_i`，流水 `RETURN_POINTS_REFUND`（`pointsUsed_i = 0` 时跳过）；
11. 按审核时该明细的发放状态处理积分：
    - `PENDING → SKIPPED`：该明细积分从未发放，不扣回，这是**正常退款路径**；
    - `GRANTED → CLAWED_BACK`：属于**特殊路径**，扣回 `pointsGranted_i`，流水 `RETURN_POINTS_CLAWBACK`，允许负余额；该分支**不表示“超过 24 小时后申请”**，只可能来自 24 小时边界竞态（申请已通过期限校验、发放任务先完成发放），或在 PM 批准超期特殊退款后由超期申请进入；
    - **积分扣回只发生在 `GRANTED → CLAWED_BACK`，不得把它写成正常退款流程的一部分；“超过 24 小时”不是该分支的成立条件**；
12. 平台 `+S_i`，流水 `+S_i`（`RETURN_CLAWBACK`）；平台 `-C_i`，流水 `-C_i`（`RETURN_REFUND`）；
13. 补贴台账 `SETTLED → REVERSED`，回填 `reversed_at`、`return_request_id`；
14. `returnRequestMapper.auditPending(...)` 条件更新 `PENDING → APPROVED`。

补充约束：

- 扣回必须条件更新 `WHERE points_grant_status='GRANTED'` 并改为 `CLAWED_BACK`；同一明细第二次审核通过时条件不再成立，不会重复扣回；
- `points_record.business_no` 使用 `RETURN-POINTS-REFUND-{orderItemId}`、`RETURN-POINTS-CLAWBACK-{orderItemId}`，唯一键兜底重复执行；
- 返还积分、扣回积分、退款资金、补贴台账冲销、退货申请状态更新必须在同一事务内完成。

**代码约束**：当前 `ReturnService.auditReturn`（约第 268–269 行）先执行 `returnRequestMapper.selectByIdForUpdate(returnId)`，再锁订单/子订单，与上述顺序不一致；批次2必须改为“普通查询预读 → 按全局顺序加锁 → 最后锁申请并重查”。这是实际执行顺序约束，不能只改文档文字。

### 6.3 审核拒绝

- 退货申请 `PENDING → REJECTED`；
- 按该明细当前发放状态分别处理：
  - `PENDING → NONE`：恢复正常发放资格，不返还/扣回积分；
  - `GRANTED`：保持 `GRANTED`，**不扣回积分**（来源同 6.1：仅 24 小时边界竞态或 PM 批准的超期特殊退款）；
  - 终态（`SKIPPED`、`CLAWED_BACK`、`LEGACY_EXCLUDED`）：保持不变；
- 不修改任何金额；
- 恢复为 `NONE` 后，该明细在满足 24 小时退款申请期结束等发放条件时，仍应正常发放积分；
- 拒绝的状态更新必须带条件：`UPDATE order_item SET points_grant_status='NONE' WHERE id=? AND points_grant_status='PENDING'`；对 `GRANTED` 不执行任何更新，避免把已发放积分改成待发放；
- 拒绝审核与 24 小时发放任务并发时，通过各自的状态条件更新保证正确：
  - 拒绝操作：`WHERE points_grant_status='PENDING'`，更新为 `NONE`；
  - 发放操作：`WHERE points_grant_status='NONE'`，更新为 `GRANTED`；
  - 发放任务只扫描 `NONE`，不会发放仍为 `PENDING` 的明细，因此不存在“已进入待退款状态的明细被正常发放”的情况；
  - 拒绝提交后状态为 `NONE`，下一轮发放任务才按 `NONE → GRANTED` 正常发放；
  - 不存在同一明细同时被拒绝（`PENDING → NONE`）和发放（`NONE → GRANTED`）的情况：两者条件分别针对 `PENDING` 与 `NONE`，不构成同一行竞争。

### 6.4 部分退款

- 只处理该 `order_item`；
- `syncOrderStatus` 仅在子订单全部明细 `APPROVED` 时更新子订单/主订单状态；
- 其他明细的积分、补贴、现金不受影响。

### 6.5 当前差异

- 当前 `refundAmount = orderItem.getAmount()`；
- 当前校验 `sellerAmount + feeAmount == refundAmount`，批次2必须改为 `sellerAmount + feeAmount == A_i`，且 `refundAmount == C_i`；
- 当前无积分返还/扣回、无补贴台账冲销。

---

## 7. 24 小时积分发放

### 7.1 触发条件

- 子订单 `COMPLETED`；
- `points_eligible_at <= now()`；
- 明细 `points_grant_status = 'NONE'`（`PENDING` 表示退款申请中，一律不发放）；
- 无 `PENDING`/`APPROVED` 退货申请。

### 7.2 发放金额

```
grant_i = floor(C_i)   // 每满 1 元得 1 积分
```

### 7.3 步骤

1. 扫描候选子订单（游标分批）；
2. 逐明细条件更新 `NONE → GRANTED`；
3. 积分账户 `+grant_i`，写 `points_record`（`business_no = POINTS-GRANT-{orderItemId}`）；
4. 更新 `points_granted`、`points_granted_at`；
5. 单条失败记录日志，不中断批次。

### 7.4 与退款并发

统一状态机：

- 退款申请（窗口内、未发放）：`NONE → PENDING`；
- 退款申请（窗口内、边界竞态已发放）：状态保持 `GRANTED`，申请不改积分状态；
- 退款申请（超期）：默认拒绝；仅在 PM 批准超期特殊退款后才可能进入，且状态保持 `GRANTED`；
- 审核通过（未发放）：`PENDING → SKIPPED`；
- 审核通过（已发放，特殊）：`GRANTED → CLAWED_BACK`；
- 审核拒绝（未发放）：`PENDING → NONE`；
- 审核拒绝（已发放）：保持 `GRANTED`，不扣回；
- 发放：`NONE → GRANTED`；
- 历史明细：`LEGACY_EXCLUDED` 为终态，任何流程不得修改；
- `SKIPPED`、`CLAWED_BACK`、`LEGACY_EXCLUDED` 均不得被退款申请改回 `PENDING`/`NONE`。

并发处理：

1. **发放 vs 退款申请**：只对 `NONE` 竞争，两边的条件更新互斥，只有一个成功。
   - 申请先成功：状态 `PENDING`，发放任务跳过；
   - 发放先成功：状态 `GRANTED`，仅当该申请已在截止时间前通过期限校验时才继续受理；申请不更新状态、不扣回积分，等待审核；超期申请默认拒绝；
   - 不允许申请把 `GRANTED` 覆盖为 `PENDING`，也不允许申请把 `SKIPPED`/`CLAWED_BACK`/`LEGACY_EXCLUDED` 覆盖为任何其他状态。
2. **发放 vs 退款审核（通过）**：审核只处理 `PENDING` 或 `GRANTED`；`PENDING` 直接 `SKIPPED`，`GRANTED` 走 `CLAWED_BACK`；发放任务只处理 `NONE`，不会处理 `PENDING`/`SKIPPED`/`CLAWED_BACK`。
3. **发放 vs 退款审核（拒绝）**：拒绝条件为 `WHERE points_grant_status='PENDING'`，更新为 `NONE`；发放条件为 `WHERE points_grant_status='NONE'`，更新为 `GRANTED`。两者条件不同，不是对同一 `PENDING` 行的竞争；拒绝提交后下一轮发放任务才会扫描到 `NONE` 并发放，拒绝本身不扣积分。
4. **退款申请 vs 退款审核**：申请只在 `NONE` 时改状态，审核通过只在 `PENDING`/`GRANTED` 两种状态上做条件更新；同一明细的积分不会被申请直接改成“已扣回”，也不会被申请改成“待发放”。
5. **重复扣回**：扣回条件为 `WHERE points_grant_status='GRANTED'` 更新为 `CLAWED_BACK`，同时 `points_record.business_no = RETURN-POINTS-CLAWBACK-{orderItemId}` 唯一；第二次审核通过时状态条件不成立且业务号重复，不会重复扣回。
6. **重复发放**：`points_record.business_no = POINTS-GRANT-{orderItemId}` 唯一，且状态只允许 `NONE → GRANTED` 一次。
7. **期限与发放的边界**：退款窗口截止时间与积分可发放时间同为 `completed_at + 24h`。窗口内提交的申请若先锁到 `order_item` 则进入 `PENDING`，发放任务不会再处理；若发放任务先把状态改为 `GRANTED`，申请按 `GRANTED` 分支受理，审核通过才扣回。不存在“截止后新建普通退款申请”的并发路径；超期特殊退款另按 6.1 的待决策事项处理。

### 7.5 现状

- 只有 7 天自动确认任务，无 24 小时发放任务；
- `order_item` 实体未映射积分字段。

---

## 8. 补贴台账生命周期

| 阶段 | `status` | `reserve_status` | 金额 | 说明 |
|---|---|---|---|---|
| 支付抵扣 | `ACCRUED` | `RESERVED` | `subsidy_amount=reserve_amount=D_i` | 平台预留补贴 |
| 结算 | `SETTLED` | `RELEASED` | 不变 | 回填结算记录 |
| 退款（已完成） | `REVERSED` | `RELEASED` | 不变 | 回填退款单，仅记账 |
| 零抵扣明细 | 无记录 | 无 | 0 | 不创建台账 |

对账规则：

```
platform_account.reserved_amount
  = SUM(points_subsidy_record.reserve_amount WHERE reserve_status='RESERVED')
```

---

## 9. 平台现金流水与对账

### 9.1 必须写流水的操作

| 操作 | `amount` | 类型 |
|---|---:|---|
| 支付 | `+ΣC_i` | `ORDER_PAYMENT` |
| 结算 | `-S_i` | `MERCHANT_SETTLEMENT` |
| 退款收回商家款 | `+S_i` | `RETURN_CLAWBACK` |
| 退款给买家 | `-C_i` | `RETURN_REFUND` |

### 9.2 不得写入流水净额的变化

- `reserved_amount` 的预留/释放；
- `held_amount` 的增减（随现金收付发生，但流水金额只记现金净额）；
- 积分发放/扣回。

### 9.3 方向

`PlatformFlow.amount` 第 27–28 行注释与现有写入一致：正数入账、负数出账。

### 9.4 不允许无流水的 `balance` 变化

当前主链路三处 `balance` 变化都同时写流水。`PlatformReserveService` 预留/释放会修改 `balance` 但不写流水，接入前必须二选一：

- 方案 A：预留只改 `reserved_amount`，现金收付由支付/结算负责；
- 方案 B：预留/释放继续改 `balance`，同时写对应平台流水。

推荐方案 A，避免现金重复计算和流水口径混乱。

### 9.5 持续对账

迁移基线后应持续满足：

```
balance = opening_balance + SUM(platform_flow.amount WHERE id > opening_flow_id)
held_amount = SUM(order_item.cash_pay_amount WHERE merchant_order.status='PAID')
reserved_amount = SUM(points_subsidy_record.reserve_amount WHERE reserve_status='RESERVED')
```

---

## 10. 并发、锁与事务

### 10.1 全局顺序基准

```
order → merchant_order → order_item → wallet(按 userId 升序)
      → points_account → platform_account → points_subsidy_record → points_record
```

该顺序只用于消解冲突；每个流程只锁实际需要且会被修改/校验的对象，不为“表面统一”增加无用锁。

### 10.2 支付

- 实际锁定：`order`（FOR UPDATE）、本次涉及的 `merchant_order`（按 id 升序）、`order_item`（按 id 升序）、买家 `wallet`、`points_account`、`platform_account`。
- 不锁定：商家钱包（支付不向商家付款）、补贴台账既有行（本次新建，靠唯一键）、`return_request`。
- 顺序：`order → merchant_order → order_item → buyer wallet → points_account → platform_account`。
- 条件更新/CAS：
  - `orderMapper.payPendingOrder`：`PENDING → PAID`；
  - `platformAccountMapper`：`balance - held - reserved >= D`；
  - `points_subsidy_record.order_item_id` 唯一；
  - `points_record.business_no` 唯一。
- 事务边界：单一事务；任何一步失败全部回滚。
- 等待关系：可能等待退款审核持有的 `order`、买家钱包、积分账户、平台账户；按 order 优先可避免环。

### 10.3 结算

- 实际锁定：`order`（若结算会更新主订单状态）、`merchant_order`（confirmReceipt 已锁）、商家 `wallet`、`platform_account`、本次涉及的 `points_subsidy_record`。
- 不锁定：买家钱包（结算不向买家付款）、`points_account`（结算不动积分）、`return_request`。
- 顺序：`order → merchant_order → merchant wallet → platform_account → subsidy`。
- 条件更新/CAS：
  - `merchantOrderMapper.confirmReceipt`：`PAID → COMPLETED`；
  - 平台释放：`balance >= S`、`held >= C`、`reserved >= D`；
  - 台账：`RESERVED → RELEASED`；
  - `settlement_record` 按 `order_item_id` 唯一。
- 事务边界：确认收货与结算同一事务。
- 等待关系：与退款审核竞争 `order`、`merchant_order`、商家钱包、平台账户；顺序一致。

### 10.4 退款申请

- 实际锁定：`order`、`merchant_order`、`order_item`；插入 `return_request`。
- 不锁定：钱包、积分账户、平台账户、补贴台账（申请阶段不动钱）。
- 顺序：`order → merchant_order → order_item → return_request(insert)`。
- 期限：`merchant_order.completed_at + 24h` 为硬截止；超期直接拒绝，普通入口不得绕过。
- 条件更新/CAS：
  - 仅当读取到 `NONE` 时执行 `NONE → PENDING`；影响 0 行说明发放任务已先把状态改为 `GRANTED`，此时不重试状态更新，按 `GRANTED` 分支继续创建申请；
  - 读取到 `GRANTED` 时不更新 `points_grant_status`，申请正常创建，是否扣回由审核决定；该分支只允许来自 24 小时边界竞态或 PM 批准的超期特殊退款；
  - 读取到 `SKIPPED`、`CLAWED_BACK`、`LEGACY_EXCLUDED` 时不得覆盖，按既有状态机拒绝或跳过；
  - `return_request` 按明细唯一（同一 `order_item_id` 只允许一条有效申请）。
- 事务边界：短事务；状态 CAS 失败不视为错误，必须重新读取状态后按分支处理，禁止无条件更新；期限校验在读取状态前完成，超期不得插入 `return_request`。
- 等待关系：与积分发放竞争 `order_item` 行；与退款审核竞争同一退货申请。

### 10.5 退款审核

- 预读：先用普通查询读取 `return_request`、`order`、`merchant_order`、`order_item`，**不提前锁定 `return_request`**。
- 实际锁定：`order` → `merchant_order` → `order_item` → 买家/商家 `wallet`（按 userId 升序）→ `points_account`（有积分变动时）→ `platform_account` → `points_subsidy_record`（有抵扣时）→ **最后** `return_request`。
- 不锁定：结算记录表（只读校验，不加锁）；商品表。
- 顺序：`order → merchant_order → order_item → wallets(升序) → points_account → platform_account → subsidy → return_request(最后)`。
- 最后锁定 `return_request` 后必须重新校验：状态仍为 `PENDING`、归属正确、与订单/明细一致；不一致立即抛异常，不执行任何资金变更。
- 条件更新/CAS：
  - `returnRequestMapper.auditPending`：`WHERE status='PENDING'` → `APPROVED/REJECTED`；
  - 台账：`SETTLED → REVERSED`；
  - `order_item.points_grant_status`：审核通过 `PENDING → SKIPPED` 或 `GRANTED → CLAWED_BACK`（`GRANTED` 仅来自 24 小时边界竞态或 PM 批准的超期特殊退款，见 6.1）；审核拒绝 `PENDING → NONE`，`GRANTED` 保持不变且不扣回；`SKIPPED`/`CLAWED_BACK`/`LEGACY_EXCLUDED` 不得覆盖；
  - 钱包/积分业务号唯一。
- 事务边界：审核、退款、积分、台账同一事务；任一失败全部回滚。
- 等待关系：与支付竞争 `order`、钱包、积分、平台；与结算竞争 `order`、`merchant_order`、商家钱包、平台；与发放竞争 `order_item`、积分账户。
- **代码约束**：当前 `ReturnService.auditReturn` 第 268–269 行先 `selectByIdForUpdate(returnId)`，且 `order_item` 为普通 `selectById`（第 279 行）；实际执行顺序与目标不一致。批次2必须先普通查询、再按全局顺序加锁、最后锁申请并重查，否则该设计无法落地。

### 10.6 积分发放

- 实际锁定：`order_item`（条件更新行锁）、`points_account`。
- 不锁定：`order`、`merchant_order`（只读校验）、钱包、平台账户、补贴台账。
- 顺序：`order_item → points_account`。
- 条件更新/CAS：`order_item.points_grant_status`：`NONE → GRANTED`；`points_record.business_no` 唯一。
- 事务边界：单个明细一个事务或小批次事务；单条失败不回滚已成功明细。
- 等待关系：与退款申请竞争 `order_item`；与退款审核竞争 `order_item`、`points_account`。

### 10.7 并发等待与死锁分析

| 并发组合 | 双方持有/等待 | 结论 |
|---|---|---|
| 支付 vs 退款审核 | 支付：order → merchant_order → order_item → buyer wallet → points → platform；退款：order → merchant_order → order_item → wallets(升序) → points → platform → subsidy → return_request | 均以 order 开头；`return_request` 最后锁，不与支付形成环；买家同时是商家时，升序钱包保证不交叉等待 |
| 结算 vs 退款审核 | 结算：order → merchant_order → merchant wallet → platform → subsidy；退款：order → merchant_order → order_item → wallets → points → platform → subsidy → return_request | 均先 order/merchant_order；退款先锁钱包再锁平台，结算不反向等待钱包，无环 |
| 积分发放 vs 退款申请 | 发放：order_item → points；申请：order → merchant_order → order_item → return_request | 只在 `order_item` 竞争；申请条件 `NONE→PENDING` 与发放条件 `NONE→GRANTED` 互斥，只有一个成功；发放先成功时申请保持 `GRANTED`，不覆盖、不扣回，无环 |
| 积分发放 vs 退款审核 | 发放：order_item → points；审核：… → order_item → wallets → points → platform → subsidy → return_request | 均先 `order_item` 后 `points_account`；`return_request` 最后锁，无环 |
| 多商家订单钱包 | 支付只锁买家钱包；每个结算只锁本商家钱包；退款按 userId 升序锁买卖双方钱包 | 不存在“同时按不同顺序锁多个商家钱包”的路径 |

期限前提：退款窗口截止时间与积分可发放时间同为 `completed_at + 24h`。表中“退款审核”出现 `GRANTED → CLAWED_BACK` 只取决于审核时明细状态，不依赖“超期申请”；窗口内申请与发放的先后由 `order_item` 行锁与条件更新决定，不改变 24 小时期限规则。超期特殊退款是否开放按 6.1 的待 PM 决策事项处理。

### 10.8 当前代码与目标顺序的差异

- 支付现状：`wallet → platform → order（最后 UPDATE）`；
- 退款审核现状：`return_request → order → merchant_order → wallet → platform`；
- 目标顺序：`order → merchant_order → order_item → wallets → points → platform → subsidy → return_request`。

当前支付持有平台等待订单，退款持有 `return_request` 等待订单，可能形成环；退款先锁 `return_request` 也与“最后锁定并重查”的设计冲突。批次2必须：

1. 支付改为 `order` 优先，再按全局顺序锁钱包/积分/平台；
2. 退款审核改为普通查询预读 → 按全局顺序加锁 → 最后锁 `return_request` 并重查状态、归属、明细一致性。

### 10.9 事务边界

- 支付、结算、退款审核均为单一 `@Transactional(rollbackFor=Exception.class)`；
- 积分发放按明细粒度事务，失败不回滚已成功明细；
- 任一步失败必须抛出运行时异常，禁止捕获后继续；
- 钱包、积分、平台、台账必须在同一事务内提交或回滚。

---

## 11. 金额公式与示例

### 11.1 示例订单

- 商家 A 明细：`A=100.00`；
- 商家 B 明细：`A=50.00`；
- 买家使用 3000 积分，`D=30.00`；
- 按比例分摊：A `D=20.00`、`C=80.00`；B `D=10.00`、`C=40.00`；
- 费率 0.005。

### 11.2 支付

| 项目 | 金额 |
|---|---:|
| 买家钱包扣款 | 120.00 |
| 平台 `balance` | +120.00 |
| 平台 `held_amount` | +120.00 |
| 平台 `reserved_amount` | +30.00 |
| 积分账户 | -3000 |
| 平台流水 | +120.00 |

### 11.3 结算

| 明细 | `A` | `fee` | `S` | `balance` | `held` | `reserved` |
|---|---:|---:|---:|---:|---:|---:|
| A | 100.00 | 0.50 | 99.50 | -99.50 | -80.00 | -20.00 |
| B | 50.00 | 0.25 | 49.75 | -49.75 | -40.00 | -10.00 |

结算后平台净变化：`balance` +120.00 -149.25 = **-29.25**，即 `fee 0.75 - 补贴 30.00`。

### 11.4 退款明细 A

| 项目 | 金额 |
|---|---:|
| 商家钱包 | -99.50 |
| 平台流水收回 | +99.50 |
| 平台流水退款 | -80.00 |
| 买家钱包 | +80.00 |
| 返还积分 | +2000 |
| 扣回已发放积分 | -80 |
| 补贴台账 | `SETTLED → REVERSED` |

> 上表“扣回已发放积分”仅在审核时明细已为 `GRANTED` 时发生，属于特殊路径：正常 24 小时窗口内的申请通常在审核时为 `PENDING`；只有 24 小时边界竞态（申请已通过期限校验、发放任务先完成发放）或 PM 批准的超期特殊退款，才会在审核时遇到 `GRANTED`。若审核时为 `PENDING`，走 `PENDING → SKIPPED`，只返还已使用积分，不产生扣回。

---

## 12. 需要修改的文件清单

| 文件 | 修改原因 | 主要内容 |
|---|---|---|
| `Order.java` / `OrderItem.java` / `MerchantOrder.java` / `SettlementRecord.java` | 实体缺积分/现金字段 | 增加 `cashPayAmount`、`pointsUsed`、`pointsDiscountAmount`、`pointsGrantStatus`、`pointsGranted`、`pointsGrantedAt`、`pointsEligibleAt` 等 |
| `OrderMapper.java` | 支付条件更新需写入金额 | `payPendingOrder` 增加现金、抵扣、积分参数 |
| `MerchantOrderMapper.java` | 结算/发放扫描 | 增加 `points_eligible_at` 写入、待发放扫描、状态 CAS |
| `OrderItemMapper.java` | 积分发放状态机 | 增加 `NONE→GRANTED`、`PENDING→SKIPPED`、`GRANTED→CLAWED_BACK` 条件更新 |
| `SettlementRecordMapper.java` | 结算快照 | 写入 `cash_pay_amount`、`points_discount_amount` |
| `PointsAccountMapper.java` / `PointsRecordMapper.java` | 发放/扣回 | 增加对应查询与流水插入 |
| `PointsSubsidyRecordMapper.java` | 退款冲销 | 增加 `SETTLED→REVERSED` 条件更新 |
| `PlatformAccountMapper.java` | 支付/结算金额 | 明确 `receivePayment`、`settleItem` 条件更新 |
| `OrderService.java` | 支付接入 | 分摊、扣积分、预留、写流水、保存金额 |
| `MerchantOrderService.java` | 确认收货 | 设置 `points_eligible_at` |
| `SettlementService.java` | 结算接入 | 逐明细释放 held/reserved、更新台账、流水金额 |
| `ReturnService.java` | 退款接入 | 按 `cashPay` 退款、返还/扣回积分、冲销台账 |
| `PlatformReserveService.java` | 职责拆分 | 避免与支付/结算重复修改现金 |
| `PointsAccountService.java` | 发放/扣回 | 增加 `grantPoints`、`clawbackPoints` |
| 新增 `PointsGrantService` / `PointsGrantScheduler` | 24 小时发放 | 扫描、发放、幂等 |
| `PointsController` / DTO | 可选 | 支付预览、可用积分查询 |

**不修改**：SQL 迁移脚本（冻结）、Vue 页面（除后续必要的抵扣入口）、已确认业务规则。

---

## 13. 分批实施与回归测试

### 13.1 实施顺序

1. **数据模型**：实体、Mapper、DTO 补齐字段；不改变现有行为。
2. **支付**：分摊、积分扣减、准备金预留、held 增加、流水改为实付现金。
3. **结算**：逐明细释放 held/reserved、补贴台账释放、流水金额核对。
4. **24 小时发放**：新增定时任务与积分发放。
5. **退款**：按 cashPay 退款、积分返还/扣回、补贴台账冲销。
6. **对账与回归**：平台三字段、积分流水、补贴台账、现金流水平衡。

### 13.2 测试计划

| 类型 | 内容 |
|---|---|
| 单元测试 | 积分不足拒绝支付、整单 0.01 元下限、单明细 0 元现金、分摊尾差、100 倍数校验、支付幂等、结算释放、退款返还/扣回、拒绝后恢复发放、发放幂等、失败回滚 |
| 并发测试 | 重复支付、支付与退款并发、发放与退款申请并发、发放与退款审核并发、结算重复执行（Mockito/内存锁模拟，不等同真实 MySQL） |
| 真实数据库测试 | 行锁、唯一键、事务回滚、并发条件更新（需 PM 批准后执行） |
| HTTP 联调 | 支付、确认收货、退款、积分查询 |
| 浏览器 E2E | 抵扣入口、积分余额/流水、退款结果 |

---

## 14. 当前无法确认的问题与证据缺口

已确认、不再列为待确认项：

- 正常支付抵扣必须校验买家可用积分充足，不足拒绝支付；负余额只用于退款扣回。
- 0.01 元现金限制是整单规则，不要求逐明细保留 0.01 元。
- 退款状态流转：申请未发放 `NONE → PENDING`、申请已发放（仅 24 小时边界竞态或 PM 批准的超期特殊退款）保持 `GRANTED`；通过 `PENDING → SKIPPED`，已发放特殊路径 `GRANTED → CLAWED_BACK`；拒绝 `PENDING → NONE`，已发放保持 `GRANTED` 且不扣回。
- 正常退款期限严格为 `merchant_order.completed_at + 24 小时`，窗口关闭后普通入口不再受理；超期特殊退款是否开放、申请/审核主体与权限等事项**待 PM 决策**（见 6.1），明确前不得实现。

仍需确认：

| # | 问题 | 现状 | 需要确认 |
|---|---|---|---|
| 1 | 平台流水按整单还是按明细 | 当前支付一条整单流水，结算/退款按明细 | 统一口径 |
| 2 | 部分退款后子订单状态 | 当前 `syncOrderStatus` 仅在全部明细通过时更新 | 是否改为 `REFUNDED`/部分退款状态 |
| 3 | 补贴台账退款状态 | 当前无冲销方法 | 是否使用 `REVERSED` 及是否回填 `return_request_id` |
| 4 | 批次2 held 维护 | 当前代码未维护 | 必须在支付/结算实现后重新核对 |
| 5 | 11-1 v1.2 完整状态机 | 代码未体现 | 需对照已验收设计文档逐条确认 |
| 6 | 24 小时发放任务调度频率 | 当前无任务 | 与 7 天自动确认任务的执行时间是否重叠、是否需要错峰 |
| 7 | 超期特殊退款 | 现有规则只允许 `completed_at + 24h` 内申请；`GRANTED` 仅边界竞态可达 | 是否开放超期入口；申请/审核主体；期限上限与凭证；是否必填原因；接口与记录方式；是否单独状态或字段 |

---

## 15. 结论

批次2的核心不是新增页面，而是把“现金、托管、准备金、积分、补贴台账”五类数据在同一事务内对齐。现有代码只覆盖现金余额，批次2必须补齐：

1. 支付侧：实付现金入账、托管增加、准备金预留、积分扣减、补贴台账新增；
2. 结算侧：托管释放、准备金释放、补贴台账结算、商家结算；
3. 退款侧：按实付现金退款、积分返还/扣回、补贴台账冲销；
4. 发放侧：24 小时后按实付现金向下取整发放积分；
5. 对账侧：三字段等式与现金流水平衡持续成立。

在上述实现完成前，任何 SQL 迁移后的真实资金写入都不应开放。
