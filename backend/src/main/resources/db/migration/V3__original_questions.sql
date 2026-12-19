INSERT INTO knowledge_point(id,parent_id,subject,code,title) VALUES
(10,NULL,'CALCULUS','KP10','函数与极限'),
(11,10,'CALCULUS','KP11','函数极限'),
(20,NULL,'CALCULUS','KP20','一元微分学'),
(21,20,'CALCULUS','KP21','导数与单调性'),
(22,20,'CALCULUS','KP22','隐函数求导'),
(30,NULL,'CALCULUS','KP30','一元积分学'),
(31,30,'CALCULUS','KP31','定积分计算'),
(40,NULL,'LINEAR_ALGEBRA','KP40','行列式与矩阵'),
(41,40,'LINEAR_ALGEBRA','KP41','行列式计算'),
(42,40,'LINEAR_ALGEBRA','KP42','逆矩阵'),
(50,NULL,'LINEAR_ALGEBRA','KP50','向量与方程组'),
(51,50,'LINEAR_ALGEBRA','KP51','秩与解空间'),
(52,50,'LINEAR_ALGEBRA','KP52','线性相关性'),
(60,NULL,'LINEAR_ALGEBRA','KP60','特征值与特征向量'),
(61,60,'LINEAR_ALGEBRA','KP61','特征值计算'),
(70,NULL,'PROBABILITY_STATS','KP70','随机事件'),
(71,70,'PROBABILITY_STATS','KP71','条件概率'),
(72,70,'PROBABILITY_STATS','KP72','独立试验'),
(80,NULL,'PROBABILITY_STATS','KP80','随机变量'),
(81,80,'PROBABILITY_STATS','KP81','数字特征'),
(82,80,'PROBABILITY_STATS','KP82','连续型分布'),
(90,NULL,'PROBABILITY_STATS','KP90','数理统计'),
(91,90,'PROBABILITY_STATS','KP91','样本统计量');

INSERT INTO question(id,stable_code,revision) VALUES (1,'MA001',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (1,1,1,'PUBLISHED','SINGLE',1,'求 $\\lim_{x\\to0}\\frac{\\sin(3x)}{x}$。','[{"id":"A","text":"$1$"},{"id":"B","text":"$3$"},{"id":"C","text":"$0$"},{"id":"D","text":"$9$"}]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (1,'MATH_1'),(1,'MATH_2'),(1,'MATH_3');
INSERT INTO solution VALUES (1,'B','["令 $t=3x$，则 $x=t/3$，且 $t\\\\to0$。","原式化为 $3\\\\lim_{t\\\\to0}\\\\frac{\\\\sin t}{t}=3$。"]','使用基本极限时，分母应和正弦的自变量相同。');
UPDATE question SET current_version_id=1 WHERE id=1;

INSERT INTO question(id,stable_code,revision) VALUES (2,'MA002',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (2,2,1,'PUBLISHED','NUMERIC',2,'计算 $\\lim_{x\\to0}\\frac{1-\\cos(4x)}{x^2}$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (2,'MATH_1'),(2,'MATH_2'),(2,'MATH_3');
INSERT INTO solution VALUES (2,'8','["半角公式给出 $1-\\\\cos(4x)=2\\\\sin^2(2x)$。","提取系数后得到 $8(\\\\frac{\\\\sin(2x)}{2x})^2\\\\to8$。"]','余弦差是二阶无穷小，须保留平方系数。');
UPDATE question SET current_version_id=2 WHERE id=2;

INSERT INTO question(id,stable_code,revision) VALUES (3,'MA003',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (3,3,1,'PUBLISHED','SINGLE',2,'求 $\\lim_{x\\to0}\\frac{\\ln(1+2x)}{e^{3x}-1}$。','[{"id":"A","text":"$3/2$"},{"id":"B","text":"$1/3$"},{"id":"C","text":"$2/3$"},{"id":"D","text":"$6$"}]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (3,'MATH_1'),(3,'MATH_2'),(3,'MATH_3');
INSERT INTO solution VALUES (3,'C','["在零点附近，$\\\\ln(1+2x)\\\\sim2x$，$e^{3x}-1\\\\sim3x$。","分子分母分别作等价替换，得到 $\\\\lim_{x\\\\to0}\\\\frac{2x}{3x}=\\\\frac23$。"]','两个函数的一阶项均非零，可以直接作商。');
UPDATE question SET current_version_id=3 WHERE id=3;

INSERT INTO question(id,stable_code,revision) VALUES (4,'MA004',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (4,4,1,'PUBLISHED','NUMERIC',2,'计算 $\\lim_{x\\to0}\\frac{\\sqrt{1+6x}-1}{x}$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (4,'MATH_1'),(4,'MATH_2'),(4,'MATH_3');
INSERT INTO solution VALUES (4,'3','["分子分母同乘 $\\\\sqrt{1+6x}+1$，分子变为 $6x$。","约去 $x$ 后，极限为 $6/(1+1)=3$。"]','根式差可以通过共轭因子有理化。');
UPDATE question SET current_version_id=4 WHERE id=4;

INSERT INTO question(id,stable_code,revision) VALUES (5,'MA005',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (5,5,1,'PUBLISHED','SINGLE',3,'求 $\\lim_{x\\to0}\\frac{e^x-1-x}{x^2}$。','[{"id":"A","text":"$1/2$"},{"id":"B","text":"$1$"},{"id":"C","text":"$0$"},{"id":"D","text":"$2$"}]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (5,'MATH_1'),(5,'MATH_2'),(5,'MATH_3');
INSERT INTO solution VALUES (5,'A','["展开 $e^x=1+x+\\\\frac{x^2}2+o(x^2)$。","减去常数与一次项，除以 $x^2$，剩下 $\\\\frac12+o(1)$。"]','发生低阶项抵消时应保留首个未抵消项。');
UPDATE question SET current_version_id=5 WHERE id=5;

INSERT INTO question(id,stable_code,revision) VALUES (6,'MA006',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (6,6,1,'PUBLISHED','NUMERIC',3,'计算 $\\lim_{x\\to0}\\frac{\\tan x-\\sin x}{x^3}$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (6,'MATH_1'),(6,'MATH_2'),(6,'MATH_3');
INSERT INTO solution VALUES (6,'1/2','["分子写成 $\\\\sin x(1-\\\\cos x)/\\\\cos x$。","将式子拆为 $\\\\frac{\\\\sin x}x\\\\frac{1-\\\\cos x}{x^2}\\\\frac1{\\\\cos x}$，三个因子分别趋于 $1,\\\\frac12,1$。"]','先合并差式再使用等价无穷小。');
UPDATE question SET current_version_id=6 WHERE id=6;

INSERT INTO question(id,stable_code,revision) VALUES (7,'MA007',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (7,7,1,'PUBLISHED','NUMERIC',3,'求 $\\lim_{x\\to+\\infty}x(\\sqrt{x^2+5}-x)$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (7,'MATH_1'),(7,'MATH_2'),(7,'MATH_3');
INSERT INTO solution VALUES (7,'5/2','["将根式差有理化，得到 $\\\\frac{5x}{\\\\sqrt{x^2+5}+x}$。","因 $x>0$，分子分母同除以 $x$，结果趋于 $5/(1+1)$。"]','注意正负无穷处根式提取因子的符号。');
UPDATE question SET current_version_id=7 WHERE id=7;

INSERT INTO question(id,stable_code,revision) VALUES (8,'MA008',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (8,8,1,'PUBLISHED','SINGLE',4,'计算 $\\lim_{x\\to0}\\frac{\\ln(1+x)-\\sin x}{x^2}$。','[{"id":"A","text":"$0$"},{"id":"B","text":"$1/2$"},{"id":"C","text":"$1$"},{"id":"D","text":"$-1/2$"}]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (8,'MATH_1'),(8,'MATH_2'),(8,'MATH_3');
INSERT INTO solution VALUES (8,'D','["展开 $\\\\ln(1+x)=x-x^2/2+o(x^2)$，而 $\\\\sin x=x+o(x^2)$。","一次项抵消，分子是 $-x^2/2+o(x^2)$，除后得 $-1/2$。"]','正弦函数在零点的二阶项系数为零。');
UPDATE question SET current_version_id=8 WHERE id=8;

INSERT INTO question(id,stable_code,revision) VALUES (9,'MA009',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (9,9,1,'PUBLISHED','NUMERIC',4,'计算 $\\lim_{x\\to0}\\frac{\\int_0^x t\\sin(2t)\\,dt}{x^3}$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (9,'MATH_1'),(9,'MATH_2'),(9,'MATH_3');
INSERT INTO solution VALUES (9,'2/3','["分子分母均趋零，利用变上限积分求导和洛必达法则。","化为 $\\\\lim_{x\\\\to0}\\\\frac{x\\\\sin(2x)}{3x^2}=\\\\frac23\\\\lim_{x\\\\to0}\\\\frac{\\\\sin(2x)}{2x}$。"]','分母导数在去心邻域内非零，导数之比的极限存在。');
UPDATE question SET current_version_id=9 WHERE id=9;

INSERT INTO question(id,stable_code,revision) VALUES (10,'MA010',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (10,10,1,'PUBLISHED','NUMERIC',5,'计算 $\\lim_{x\\to0}\\frac{(1+x)^{1/x}-e}{ex}$。','[]',11,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (10,'MATH_1'),(10,'MATH_2'),(10,'MATH_3');
INSERT INTO solution VALUES (10,'-1/2','["令 $u=\\\\ln(1+x)/x-1=-x/2+o(x)$。","原式为 $(e^u-1)/x$，拆为 $\\\\frac{e^u-1}{u}\\\\frac ux$，极限为 $1\\\\cdot(-1/2)$。"]','先用对数处理幂指函数，再求一阶偏差。');
UPDATE question SET current_version_id=10 WHERE id=10;

INSERT INTO question(id,stable_code,revision) VALUES (11,'MA011',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (11,11,1,'PUBLISHED','SINGLE',2,'设 $f(x)=x^2e^{2x}$，求 $f''''(0)$。','[{"id":"A","text":"$0$"},{"id":"B","text":"$2$"},{"id":"C","text":"$4$"},{"id":"D","text":"$1$"}]',21,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (11,'MATH_1'),(11,'MATH_2'),(11,'MATH_3');
INSERT INTO solution VALUES (11,'B','["乘积求导得 $f''(x)=(2x+2x^2)e^{2x}$。","再求导得 $f''''(x)=(2+8x+4x^2)e^{2x}$，代入零点得到 $2$。"]','也可将二次项系数乘以 $2!$。');
UPDATE question SET current_version_id=11 WHERE id=11;

INSERT INTO question(id,stable_code,revision) VALUES (12,'MA012',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (12,12,1,'PUBLISHED','NUMERIC',3,'设 $x^2+xy+y^2=7$，求曲线在 $(1,2)$ 处的切线斜率。','[]',22,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (12,'MATH_1'),(12,'MATH_2'),(12,'MATH_3');
INSERT INTO solution VALUES (12,'-4/5','["两边对 $x$ 求导得 $2x+y+(x+2y)y''=0$。","代入 $(1,2)$ 得 $4+5y''=0$，故 $y''=-4/5$。"]','该点对 $y$ 的偏导为 5，局部可解出隐函数。');
UPDATE question SET current_version_id=12 WHERE id=12;

INSERT INTO question(id,stable_code,revision) VALUES (13,'MA013',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (13,13,1,'PUBLISHED','NUMERIC',2,'计算 $\\int_0^1 6x(1+x^2)^2\\,dx$。','[]',31,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (13,'MATH_1'),(13,'MATH_2'),(13,'MATH_3');
INSERT INTO solution VALUES (13,'7','["令 $u=1+x^2$，则 $6x\\\\,dx=3\\\\,du$，上下限变为 1 和 2。","积分为 $\\\\int_1^2 3u^2\\\\,du=2^3-1=7$。"]','定积分换元时上下限也要相应改变。');
UPDATE question SET current_version_id=13 WHERE id=13;

INSERT INTO question(id,stable_code,revision) VALUES (14,'MA014',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (14,14,1,'PUBLISHED','SINGLE',3,'求 $\\int_0^1 x\\ln(1+x)\\,dx$。','[{"id":"A","text":"$1/2$"},{"id":"B","text":"$1/3$"},{"id":"C","text":"$1/4$"},{"id":"D","text":"$1$"}]',31,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (14,'MATH_1'),(14,'MATH_2'),(14,'MATH_3');
INSERT INTO solution VALUES (14,'C','["分部积分得到 $\\\\frac12\\\\ln2-\\\\frac12\\\\int_0^1\\\\frac{x^2}{1+x}\\\\,dx$。","因 $\\\\frac{x^2}{1+x}=x-1+\\\\frac1{1+x}$，积分项为 $-1/2+\\\\ln2$，代回得 $1/4$。"]','对数项消去后得到有理数。');
UPDATE question SET current_version_id=14 WHERE id=14;

INSERT INTO question(id,stable_code,revision) VALUES (15,'MA015',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (15,15,1,'PUBLISHED','NUMERIC',2,'设 $A=\\begin{pmatrix}2&-1\\\\3&4\\end{pmatrix}$，求 $\\det(2A)$。','[]',41,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (15,'MATH_1'),(15,'MATH_2'),(15,'MATH_3');
INSERT INTO solution VALUES (15,'44','["二阶矩阵的行列式为 $2\\\\cdot4-(-1)\\\\cdot3=11$。","矩阵整体乘 2 相当于两行各乘 2，因此结果为 $2^2\\\\cdot11=44$。"]','行列式的缩放次数等于矩阵阶数。');
UPDATE question SET current_version_id=15 WHERE id=15;

INSERT INTO question(id,stable_code,revision) VALUES (16,'MA016',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (16,16,1,'PUBLISHED','SINGLE',2,'矩阵 $\\begin{pmatrix}1&2&0\\\\0&3&1\\\\2&0&1\\end{pmatrix}$ 的行列式是？','[{"id":"A","text":"$3$"},{"id":"B","text":"$-1$"},{"id":"C","text":"$5$"},{"id":"D","text":"$7$"}]',41,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (16,'MATH_1'),(16,'MATH_2'),(16,'MATH_3');
INSERT INTO solution VALUES (16,'D','["按第一行展开，得到 $1(3-0)-2(0-2)$。","计算得 $3+4=7$。"]','第一行代数余子式的符号依次为正、负、正。');
UPDATE question SET current_version_id=16 WHERE id=16;

INSERT INTO question(id,stable_code,revision) VALUES (17,'MA017',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (17,17,1,'PUBLISHED','NUMERIC',2,'设 $A=\\begin{pmatrix}3&1\\\\1&2\\end{pmatrix}$，求 $A^{-1}$ 左上角元素。','[]',42,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (17,'MATH_1'),(17,'MATH_2'),(17,'MATH_3');
INSERT INTO solution VALUES (17,'2/5','["行列式为 $6-1=5$，故逆矩阵存在。","逆矩阵等于伴随矩阵除以 5，左上角代数余子式为 2，答案为 $2/5$。"]','对角元素对应的余子式在转置后位置不变。');
UPDATE question SET current_version_id=17 WHERE id=17;

INSERT INTO question(id,stable_code,revision) VALUES (18,'MA018',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (18,18,1,'PUBLISHED','SINGLE',2,'求矩阵 $\\begin{pmatrix}1&2&3\\\\2&4&6\\\\0&1&1\\end{pmatrix}$ 的秩。','[{"id":"A","text":"$0$"},{"id":"B","text":"$1$"},{"id":"C","text":"$2$"},{"id":"D","text":"$3$"}]',51,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (18,'MATH_1'),(18,'MATH_2'),(18,'MATH_3');
INSERT INTO solution VALUES (18,'C','["第二行是第一行的两倍，因此秩至多为 2。","第一、三行前两列组成的二阶子式为 1，故秩至少为 2。"]','用非零子式给出下界，结合相关关系确定秩。');
UPDATE question SET current_version_id=18 WHERE id=18;

INSERT INTO question(id,stable_code,revision) VALUES (19,'MA019',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (19,19,1,'PUBLISHED','NUMERIC',3,'齐次方程组 $Ax=0$ 有 6 个未知数，且 $r(A)=4$，基础解系有几个向量？','[]',51,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (19,'MATH_1'),(19,'MATH_2'),(19,'MATH_3');
INSERT INTO solution VALUES (19,'2','["把系数矩阵化为阶梯形，可见有 4 个主元变量。","剩余 $6-4=2$ 个自由变量，解空间维数为 2。"]','基础解系的向量个数等于解空间维数。');
UPDATE question SET current_version_id=19 WHERE id=19;

INSERT INTO question(id,stable_code,revision) VALUES (20,'MA020',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (20,20,1,'PUBLISHED','NUMERIC',3,'求使向量 $(1,0,2),(0,1,3),(2,1,a)$ 线性相关的 $a$。','[]',52,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (20,'MATH_1'),(20,'MATH_2'),(20,'MATH_3');
INSERT INTO solution VALUES (20,'7','["前两个向量线性无关，第三个应为它们的线性组合。","由前两分量知组合系数为 2 和 1，故 $a=2\\\\cdot2+3=7$。"]','代入 7 确实使第三个向量由前两个表示。');
UPDATE question SET current_version_id=20 WHERE id=20;

INSERT INTO question(id,stable_code,revision) VALUES (21,'MA021',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (21,21,1,'PUBLISHED','SINGLE',2,'矩阵 $\\begin{pmatrix}4&1\\\\1&4\\end{pmatrix}$ 的最小特征值为？','[{"id":"A","text":"$3$"},{"id":"B","text":"$4$"},{"id":"C","text":"$5$"},{"id":"D","text":"$2$"}]',61,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (21,'MATH_1'),(21,'MATH_2'),(21,'MATH_3');
INSERT INTO solution VALUES (21,'A','["特征方程为 $(4-\\\\lambda)^2-1=0$。","两根分别为 3 和 5，取较小者 3。"]','实对称矩阵的特征值为实数。');
UPDATE question SET current_version_id=21 WHERE id=21;

INSERT INTO question(id,stable_code,revision) VALUES (22,'MA022',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (22,22,1,'PUBLISHED','NUMERIC',3,'三阶矩阵 $A$ 的特征值为 $1,2,4$，求 $\\det(A^2+I)$。','[]',61,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (22,'MATH_1'),(22,'MATH_2'),(22,'MATH_3');
INSERT INTO solution VALUES (22,'170','["多项式映射后特征值为 $1^2+1,2^2+1,4^2+1$。","行列式是特征值的乘积，故 $2\\\\cdot5\\\\cdot17=170$。"]','多项式作用在每个特征值上，重数计入乘积。');
UPDATE question SET current_version_id=22 WHERE id=22;

INSERT INTO question(id,stable_code,revision) VALUES (23,'MA023',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (23,23,1,'PUBLISHED','NUMERIC',1,'已知 $P(A)=1/2$，$P(A\\cap B)=1/6$，求 $P(B\\mid A)$。','[]',71,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (23,'MATH_1'),(23,'MATH_3');
INSERT INTO solution VALUES (23,'1/3','["条件概率定义给出 $P(B\\\\mid A)=P(A\\\\cap B)/P(A)$。","代入得 $(1/6)/(1/2)=1/3$。"]','条件事件是 A，分母取 A 的概率。');
UPDATE question SET current_version_id=23 WHERE id=23;

INSERT INTO question(id,stable_code,revision) VALUES (24,'MA024',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (24,24,1,'PUBLISHED','SINGLE',3,'等概率选甲、乙两箱之一。取到红球的概率在甲箱为 $3/4$，乙箱为 $1/4$。已取到红球，选中甲箱的概率为？','[{"id":"A","text":"$1/4$"},{"id":"B","text":"$1/2$"},{"id":"C","text":"$3/4$"},{"id":"D","text":"$1$"}]',71,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (24,'MATH_1'),(24,'MATH_3');
INSERT INTO solution VALUES (24,'C','["全概率公式给出红球概率 $(3/4+1/4)/2=1/2$。","甲箱且红球的概率为 $3/8$，除以 $1/2$ 得 $3/4$。"]','已知抽取结果，应使用贝叶斯公式反推来源。');
UPDATE question SET current_version_id=24 WHERE id=24;

INSERT INTO question(id,stable_code,revision) VALUES (25,'MA025',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (25,25,1,'PUBLISHED','NUMERIC',2,'独立重复试验 4 次，每次成功概率为 $1/2$，恰好成功 2 次的概率是多少？','[]',72,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (25,'MATH_1'),(25,'MATH_3');
INSERT INTO solution VALUES (25,'3/8','["指定两次成功、另外两次失败的概率为 $(1/2)^4$。","选取成功位置有 $\\\\binom42=6$ 种，故概率为 $6/16=3/8$。"]','利用二项分布计数，避免漏掉排列方式。');
UPDATE question SET current_version_id=25 WHERE id=25;

INSERT INTO question(id,stable_code,revision) VALUES (26,'MA026',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (26,26,1,'PUBLISHED','SINGLE',2,'随机变量 $X$ 取 $0,1,2$ 的概率分别为 $1/4,1/2,1/4$。求 $D(X)$。','[{"id":"A","text":"$1$"},{"id":"B","text":"$1/2$"},{"id":"C","text":"$1/4$"},{"id":"D","text":"$2$"}]',81,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (26,'MATH_1'),(26,'MATH_3');
INSERT INTO solution VALUES (26,'B','["计算 $E(X)=1$，$E(X^2)=1/2+4/4=3/2$。","方差为 $E(X^2)-[E(X)]^2=3/2-1=1/2$。"]','先求二阶原点矩，再减去均值平方。');
UPDATE question SET current_version_id=26 WHERE id=26;

INSERT INTO question(id,stable_code,revision) VALUES (27,'MA027',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (27,27,1,'PUBLISHED','NUMERIC',3,'已知 $D(X)=2,D(Y)=3,\\operatorname{Cov}(X,Y)=1$，求 $D(2X-Y)$。','[]',81,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (27,'MATH_1'),(27,'MATH_3');
INSERT INTO solution VALUES (27,'7','["展开 $D(2X-Y)=4D(X)+D(Y)-4\\\\operatorname{Cov}(X,Y)$。","代入得 $8+3-4=7$。"]','系数不同号使协方差项为负。');
UPDATE question SET current_version_id=27 WHERE id=27;

INSERT INTO question(id,stable_code,revision) VALUES (28,'MA028',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (28,28,1,'PUBLISHED','NUMERIC',2,'设 $X$ 在区间 $[1,5]$ 上服从均匀分布，求 $P(2<X<4)$。','[]',82,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (28,'MATH_1'),(28,'MATH_3');
INSERT INTO solution VALUES (28,'1/2','["区间内密度为 $1/(5-1)=1/4$。","积分区间长为 $4-2=2$，概率为 $2/4=1/2$。"]','连续分布的单点概率为零，端点取舍不影响答案。');
UPDATE question SET current_version_id=28 WHERE id=28;

INSERT INTO question(id,stable_code,revision) VALUES (29,'MA029',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (29,29,1,'PUBLISHED','SINGLE',2,'总体方差为 18，从中抽取容量为 6 的独立同分布样本，样本均值的方差为？','[{"id":"A","text":"$18$"},{"id":"B","text":"$6$"},{"id":"C","text":"$3$"},{"id":"D","text":"$1/2$"}]',91,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (29,'MATH_1'),(29,'MATH_3');
INSERT INTO solution VALUES (29,'C','["独立样本之和的方差为 $6\\\\cdot18$。","均值为和的 $1/6$，方差缩小为原来的 $1/36$，得到 $18/6=3$。"]','常数乘随机变量时方差乘常数的平方。');
UPDATE question SET current_version_id=29 WHERE id=29;

INSERT INTO question(id,stable_code,revision) VALUES (30,'MA030',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (30,30,1,'PUBLISHED','NUMERIC',3,'样本观测值为 $1,3,5$，求以 $n-1$ 为分母的样本方差。','[]',91,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (30,'MATH_1'),(30,'MATH_3');
INSERT INTO solution VALUES (30,'4','["样本均值为 3，离均差平方和为 $(-2)^2+0^2+2^2=8$。","除以自由度 $3-1=2$，得到 $8/2=4$。"]','题目指定了分母，避免与二阶样本中心矩混淆。');
UPDATE question SET current_version_id=30 WHERE id=30;

INSERT INTO question(id,stable_code,revision) VALUES (31,'MA031',1);
INSERT INTO question_version(id,question_id,version_no,status,kind,difficulty,stem,options_json,primary_point_id,syllabus_year,source_note)
VALUES (31,31,1,'PUBLISHED','SUBJECTIVE',3,'证明对任意 $x>0$，有 $\\ln(1+x)<x$。','[]',21,2027,'研数竞技场原创 · 首版验算');
INSERT INTO version_exam VALUES (31,'MATH_1'),(31,'MATH_2'),(31,'MATH_3');
INSERT INTO solution VALUES (31,'构造差函数并说明其严格递增。','["令 $g(x)=x-\\\\ln(1+x)$，则 $g(0)=0$。","当 $x>0$ 时，$g''(x)=x/(1+x)>0$，因此 $g(x)>g(0)=0$。"]','自评时检查定义域、端点和导数符号是否完整。');
UPDATE question SET current_version_id=31 WHERE id=31;
