# Especificação financeira — Prumo

Status: regras de negócio aprovadas pelo responsável do produto; implementação técnica em etapas. Este documento não afirma que todos os módulos descritos já estejam disponíveis no aplicativo.

## 1. Escopo aprovado

O produto deve suportar múltiplas empresas com isolamento obrigatório de dados. Cada empresa terá cadastros, vendas, estoque, contas, configurações tributárias, relatórios, usuários/permissões e fechamentos próprios. Nenhuma consulta, exportação, backup ou cálculo pode misturar empresas.

## 2. DRE por competência e fluxo de caixa

A DRE reconhece receitas e despesas na data de competência. O fluxo de caixa registra somente movimentos realizados na data efetiva de recebimento ou pagamento. Uma venda a prazo reconhece a receita integral na competência da venda e cria recebíveis; cada parcela recebida gera um movimento de caixa próprio. Pagamentos parciais e mistos são permitidos.

## 3. Estrutura gerencial da DRE

- Receita bruta de vendas.
- (-) descontos, devoluções e tributos incidentes sobre vendas.
- (=) receita líquida.
- (-) CMV.
- (=) lucro bruto.
- (-) comissões sobre o valor bruto das vendas.
- (-) despesas operacionais, inclusive pró-labore.
- (=) EBITDA gerencial.
- (-) depreciação e amortização.
- (=) EBIT.
- (+/-) resultado financeiro (juros recebidos, juros de empréstimos, tarifas e antecipação de recebíveis).
- (-) tributos incidentes sobre o lucro, quando aplicáveis.
- (=) lucro líquido gerencial.

A distribuição de lucros, adiantamentos/retiradas de sócios e principal de empréstimos não são despesas operacionais. Recebimento de empréstimo não é receita. Impostos sobre vendas são deduções da receita; não devem ser confundidos com imposto sobre o lucro. O relatório é gerencial e não substitui escrituração contábil ou orientação de contador.

## 4. Estoque e CMV

O método padrão é custo médio ponderado móvel. Cada entrada recalcula o custo médio; cada venda utiliza o custo médio vigente no instante da baixa. Compras aumentam estoque e afetam o caixa quando pagas; CMV é reconhecido na venda. O histórico do custo aplicado em cada venda é imutável. Devolução só retorna ao estoque disponível se houver condição de revenda; item danificado é perda.

## 5. Tributos e comissões

A base tributável e alíquotas são configuráveis por empresa e devem ser validadas com contador. Comissões são calculadas sobre o valor bruto da venda, com reconhecimento na competência da venda e saída de caixa no pagamento.

## 6. Despesas, ativos e financeiro

Categorias padrão: aluguel/condomínio; água, energia e internet; salários e encargos; contabilidade; marketing; software/assinaturas; transporte/logística; manutenção; outras. Categorias personalizadas são permitidas. Pró-labore é despesa operacional. Depreciação e amortização são reconhecidas mensalmente na DRE sem saída de caixa no reconhecimento. Juros e tarifas são despesas financeiras; amortização do principal não é despesa.

## 7. Recebíveis e inadimplência

Recebíveis permanecem registrados após o vencimento. Faixas: 1–30, 31–60, 61–90 e acima de 90 dias. O sistema deverá suportar cobranças, acordos, renegociações e provisão para perdas esperadas separada da baixa definitiva. Baixas exigem justificativa e preservam histórico.

## 8. Cartões e conciliação

Taxas da operadora e custo de antecipação são despesas financeiras separadas. O bruto da venda é preservado. O sistema deve conciliar venda, taxas, antecipação, valor líquido previsto e depósito efetivo.

## 9. Memória de cálculo e fechamento

Cada indicador deve apontar para os lançamentos de origem e mostrar fórmula e componentes. Lançamentos devem manter trilha de auditoria com autor, data, alteração e justificativa. Fechamento mensal bloqueia alterações silenciosas; correções geram ajustes rastreáveis. Reabertura exige autorização e justificativa.

## 10. Indicadores e filtros

Painel: faturamento bruto, receita líquida, lucro bruto, EBITDA, lucro líquido gerencial, margens bruta/EBITDA/líquida, contas a receber/pagar, fluxo de caixa, capital de giro e giro de estoque. Filtros por período, produto, vendedor e forma de pagamento; comparação mensal.

## 11. Tratamento de eventos

Descontos reduzem receita; cancelamentos estornam os efeitos da venda; devoluções revertem receita proporcionalmente; produto revendido retorna ao estoque e produto danificado é perda. Cada ajuste preserva o valor original e sua memória.

## 12. Ordem técnica recomendada

1. Núcleo financeiro puro e testes determinísticos.
2. Modelo persistente de empresas e isolamento por companyId em todas as entidades/consultas.
3. Livro de lançamentos de competência, contas a receber/pagar e parcelas.
4. Migração transacional de dados legados para uma empresa padrão, sem perda.
5. CMV/CMPM com custo histórico por venda e tratamento de devoluções.
6. Despesas, tributos, comissões, ativos e resultado financeiro.
7. Conciliação, inadimplência e provisões.
8. Fechamento, auditoria, memória de cálculo e relatórios.
9. Integração das telas e painéis.
10. Testes de migração, isolamento entre empresas, cenários financeiros e CI.

## 13. Segurança de dados

O isolamento por empresa deve ser aplicado na camada DAO/repository e não apenas por filtro visual. Exportações, restaurações, backups, relatórios e consultas agregadas precisam respeitar o escopo da empresa ativa. A ativação de múltiplas empresas não deve ocorrer até que todos os caminhos de leitura/escrita estejam escopados e cobertos por testes.
